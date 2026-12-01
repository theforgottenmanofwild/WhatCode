package main

import (
	"crypto/subtle"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

type Server struct {
	token    string
	port     int
	mgr      *Manager
	jobs     *jobTable
	fs       fsConfig
	started  time.Time
	stopOnce sync.Once
	stop     chan struct{}
}

func newServer(token string, port int, mgr *Manager) *Server {
	return &Server{token: token, port: port, mgr: mgr, jobs: newJobTable(mgr, filepath.Join(os.TempDir(), "wcterm-jobs")), fs: defaultFsConfig(), started: time.Now(), stop: make(chan struct{})}
}

func (s *Server) shutdown() { s.stopOnce.Do(func() { close(s.stop) }) }

var sessionID = regexp.MustCompile(`^[A-Za-z0-9_-]{1,64}$`)

func (s *Server) authorized(r *http.Request) bool {
	got := r.URL.Query().Get("token")
	if got == "" {
		got = r.Header.Get("X-WCTerm-Token")
	}
	return s.token != "" && subtle.ConstantTimeCompare([]byte(got), []byte(s.token)) == 1
}

// hostOK refuses a request that was not addressed to the loopback address, which is what a page on the web would
// send after tricking the browser's name lookup.
func (s *Server) hostOK(r *http.Request) bool {
	host, _, err := net.SplitHostPort(r.Host)
	if err != nil {
		host = r.Host
	}
	return host == "127.0.0.1" || host == "localhost"
}

// originOK lets through a request with no Origin (the app's own client sends none) and refuses any other Origin
// than the app's own, so a web page cannot open a terminal.
func (s *Server) originOK(r *http.Request) bool {
	o := r.Header.Get("Origin")
	return o == "" || o == "app://whatcode"
}

func (s *Server) handler() http.Handler {
	mux := http.NewServeMux()
	guard := func(h http.HandlerFunc) http.HandlerFunc {
		return func(w http.ResponseWriter, r *http.Request) {
			if !s.hostOK(r) || !s.originOK(r) || !s.authorized(r) {
				http.Error(w, "forbidden", http.StatusForbidden)
				return
			}
			s.jobs.touch()
			h(w, r)
		}
	}
	mux.HandleFunc("/ws", guard(s.handleWS))
	mux.HandleFunc("/fs", guard(s.handleFS))
	mux.HandleFunc("/git", guard(s.handleGit))
	mux.HandleFunc("/status", guard(s.handleStatus))
	mux.HandleFunc("/close-all", guard(s.handleCloseAll))
	mux.HandleFunc("/shutdown", guard(s.handleShutdown))
	mux.HandleFunc("/config", guard(s.handleConfig))
	mux.HandleFunc("/job", guard(s.handleJobWS))
	mux.HandleFunc("/jobs", guard(s.handleJobsList))
	mux.HandleFunc("/jobs/run", guard(s.handleJobsRun))
	mux.HandleFunc("/jobs/stop", guard(s.handleJobsStop))
	mux.HandleFunc("/jobs/log", guard(s.handleJobsLog))
	return mux
}

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(v)
}

func (s *Server) handleStatus(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, map[string]any{
		"version": version, "sessions": s.mgr.count(), "keepSeconds": s.mgr.keepSecs.Load(),
		"uptimeSeconds": int(time.Since(s.started).Seconds()),
	})
}

func (s *Server) handleCloseAll(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	writeJSON(w, map[string]any{"closed": s.mgr.closeAll()})
}

func (s *Server) handleShutdown(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	s.mgr.closeAll()
	writeJSON(w, map[string]any{"ok": true})
	go func() {
		time.Sleep(100 * time.Millisecond)
		s.shutdown()
	}()
}

func (s *Server) handleConfig(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	var body struct {
		KeepSeconds *int64 `json:"keepSeconds"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 4096)).Decode(&body); err != nil {
		http.Error(w, "bad body", http.StatusBadRequest)
		return
	}
	if body.KeepSeconds != nil {
		if *body.KeepSeconds < 0 {
			http.Error(w, "keepSeconds must not be negative", http.StatusBadRequest)
			return
		}
		s.mgr.keepSecs.Store(*body.KeepSeconds)
	}
	s.handleStatus(w, r)
}

func clampInt(v string, def, lo, hi int) int {
	n, err := strconv.Atoi(v)
	if err != nil {
		return def
	}
	if n < lo {
		return lo
	}
	if n > hi {
		return hi
	}
	return n
}

type control struct {
	Type string `json:"type"`
	Cols int    `json:"cols"`
	Rows int    `json:"rows"`
}

func (s *Server) handleWS(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	id := q.Get("session")
	if !sessionID.MatchString(id) {
		http.Error(w, "bad session id", http.StatusBadRequest)
		return
	}
	cols := clampInt(q.Get("cols"), 80, 1, 1000)
	rows := clampInt(q.Get("rows"), 24, 1, 1000)
	offset, offErr := strconv.ParseUint(q.Get("offset"), 10, 64)
	conn, err := upgrade(w, r)
	if err != nil {
		return
	}
	login := q.Get("login") != "0"
	sess, created, err := s.mgr.getOrCreate(id, spawnOpts{Cols: cols, Rows: rows, Cwd: q.Get("cwd"), Shell: q.Get("shell"), Login: login})
	if err != nil {
		msg, _ := json.Marshal(map[string]any{"type": "error", "message": err.Error()})
		_ = conn.writeText(string(msg))
		conn.close()
		return
	}
	if err := sess.attach(conn, created, cols, rows, offset, offErr == nil); err != nil {
		conn.close()
		return
	}
	defer func() {
		sess.detach(conn)
		conn.close()
	}()
	for {
		op, data, err := conn.readMessage()
		if err != nil {
			return
		}
		switch op {
		case opBinary:
			sess.input(data)
		case opText:
			var c control
			if json.Unmarshal(data, &c) != nil {
				continue
			}
			switch strings.ToLower(c.Type) {
			case "resize":
				if c.Cols >= 1 && c.Cols <= 1000 && c.Rows >= 1 && c.Rows <= 1000 {
					sess.resize(c.Cols, c.Rows)
				}
			case "ping":
				_ = conn.writeText(`{"type":"pong"}`)
			case "close":
				sess.close()
				return
			}
		}
	}
}

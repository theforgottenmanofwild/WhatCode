package main

import (
	"crypto/subtle"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"sync"
	"time"

	"whatcode/terminal-server/internal/fsview"
	"whatcode/terminal-server/internal/gitview"
	"whatcode/terminal-server/internal/jobs"
	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wire"
)

// Server is the HTTP face of the program: it checks every request, then hands it to the package that serves it.
type Server struct {
	token    string
	port     int
	mgr      *shell.Manager
	jobs     *jobs.Table
	fs       fsview.Config
	git      *gitview.Git
	started  time.Time
	stopOnce sync.Once
	stop     chan struct{}
}

func newServer(token string, port int, mgr *shell.Manager) *Server {
	started := time.Now()
	t := jobs.NewTable(mgr, filepath.Join(os.TempDir(), "wcterm-jobs"), started)
	fs := fsview.NewConfig(version, mgr)
	return &Server{
		token: token, port: port, mgr: mgr, jobs: t, fs: fs,
		git:     gitview.New(mgr.Env(), fs.Resolve, t.Track, mgr),
		started: started, stop: make(chan struct{}),
	}
}

func (s *Server) shutdown() { s.stopOnce.Do(func() { close(s.stop) }) }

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
			s.jobs.Touch()
			h(w, r)
		}
	}
	mux.HandleFunc("/ws", guard(s.mgr.ServeWS))
	mux.HandleFunc("/fs", guard(s.fs.ServeWS))
	mux.HandleFunc("/git", guard(s.git.ServeWS))
	mux.HandleFunc("/status", guard(s.handleStatus))
	mux.HandleFunc("/close-all", guard(s.handleCloseAll))
	mux.HandleFunc("/shutdown", guard(s.handleShutdown))
	mux.HandleFunc("/config", guard(s.handleConfig))
	mux.HandleFunc("/job", guard(s.jobs.ServeWS))
	mux.HandleFunc("/jobs", guard(s.jobs.ServeList))
	mux.HandleFunc("/jobs/run", guard(s.jobs.ServeRun))
	mux.HandleFunc("/jobs/stop", guard(s.jobs.ServeStop))
	mux.HandleFunc("/jobs/log", guard(s.jobs.ServeLog))
	return mux
}

func (s *Server) handleStatus(w http.ResponseWriter, r *http.Request) {
	wire.WriteJSON(w, map[string]any{
		"version": version, "sessions": s.mgr.Count(), "keepSeconds": s.mgr.KeepSecs.Load(),
		"uptimeSeconds": int(time.Since(s.started).Seconds()),
	})
}

func (s *Server) handleCloseAll(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	wire.WriteJSON(w, map[string]any{"closed": s.mgr.CloseAll()})
}

func (s *Server) handleShutdown(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	s.mgr.CloseAll()
	wire.WriteJSON(w, map[string]any{"ok": true})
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
		s.mgr.KeepSecs.Store(*body.KeepSeconds)
	}
	s.handleStatus(w, r)
}

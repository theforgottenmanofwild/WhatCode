package main

import (
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// stopAll ends every running job (the server is shutting down).
func (t *jobTable) stopAll() {
	t.mu.Lock()
	list := make([]*job, 0, len(t.jobs))
	for _, j := range t.jobs {
		list = append(list, j)
	}
	t.mu.Unlock()
	for _, j := range list {
		j.mu.Lock()
		if !j.exited && j.mode != "tracked" {
			killGroup(j.cmd, syscall.SIGKILL)
		}
		j.mu.Unlock()
	}
}

func jobStatusFor(err error) int {
	switch err {
	case errDuplicate:
		return http.StatusConflict
	case errTooMany:
		return http.StatusTooManyRequests
	}
	return http.StatusBadRequest
}

// handleJobsRun starts a headless job (an install): POST a jobSpec, get its number back. What it prints goes to its log.
func (s *Server) handleJobsRun(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	var spec jobSpec
	if err := json.NewDecoder(io.LimitReader(r.Body, 256<<10)).Decode(&spec); err != nil {
		http.Error(w, "bad body", http.StatusBadRequest)
		return
	}
	j, err := s.jobs.start(spec, false)
	if err != nil {
		http.Error(w, err.Error(), jobStatusFor(err))
		return
	}
	writeJSON(w, map[string]any{"id": "job:" + j.spec.ID, "pid": j.pid, "startTicks": j.startTicks})
}

// handleJobsList lists everything the server runs: {"processes":[...]}.
func (s *Server) handleJobsList(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, map[string]any{"processes": s.listProcesses()})
}

// handleJobsStop stops one thing from the list: POST /jobs/stop?id=job:x&force=1.
func (s *Server) handleJobsStop(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	found, err := s.stopProcess(r.URL.Query().Get("id"), r.URL.Query().Get("force") == "1")
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	writeJSON(w, map[string]any{"found": found})
}

// handleJobsLog sends a part of a job's log: GET /jobs/log?id=job:x&offset=0&max=65536. The header X-Log-Size is the
// size of the log now, so the app can ask for more from there.
func (s *Server) handleJobsLog(w http.ResponseWriter, r *http.Request) {
	id := r.URL.Query().Get("id")
	if !strings.HasPrefix(id, "job:") {
		http.Error(w, "no log", http.StatusNotFound)
		return
	}
	s.jobs.mu.Lock()
	j := s.jobs.jobs[strings.TrimPrefix(id, "job:")]
	s.jobs.mu.Unlock()
	if j == nil || j.logPath == "" {
		http.Error(w, "no log", http.StatusNotFound)
		return
	}
	offset, _ := strconv.ParseInt(r.URL.Query().Get("offset"), 10, 64)
	max := int64(clampInt(r.URL.Query().Get("max"), 64<<10, 1, 1<<20))
	f, err := os.Open(j.logPath)
	if err != nil {
		http.Error(w, "no log", http.StatusNotFound)
		return
	}
	defer f.Close()
	st, err := f.Stat()
	if err != nil {
		http.Error(w, "no log", http.StatusNotFound)
		return
	}
	if offset < 0 || offset > st.Size() {
		offset = st.Size()
	}
	n := st.Size() - offset
	if n > max {
		n = max
	}
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	w.Header().Set("X-Log-Size", strconv.FormatInt(st.Size(), 10))
	_, _ = io.Copy(w, io.NewSectionReader(f, offset, n))
}

// handleJobWS runs a program with plain pipes and relays them over a WebSocket: the first message the app sends is the
// jobSpec as text; after that, binary messages go to the program's input and what it writes comes back as binary
// messages. The program ends when the connection does. Text messages from the server: started, exit, error.
func (s *Server) handleJobWS(w http.ResponseWriter, r *http.Request) {
	conn, err := upgrade(w, r)
	if err != nil {
		return
	}
	defer conn.close()
	_ = conn.c.SetReadDeadline(time.Now().Add(10 * time.Second))
	op, data, err := conn.readMessage()
	_ = conn.c.SetReadDeadline(time.Time{})
	fail := func(msg string) {
		b, _ := json.Marshal(map[string]any{"type": "error", "message": msg})
		_ = conn.writeText(string(b))
	}
	if err != nil || op != opText {
		fail("the first message must be the job")
		return
	}
	var spec jobSpec
	if json.Unmarshal(data, &spec) != nil {
		fail("bad job")
		return
	}
	j, err := s.jobs.start(spec, true)
	if err != nil {
		fail(err.Error())
		return
	}
	hello, _ := json.Marshal(map[string]any{"type": "started", "id": "job:" + spec.ID, "pid": j.pid, "startTicks": j.startTicks})
	_ = conn.writeText(string(hello))

	done := make(chan struct{})
	go func() {
		defer close(done)
		buf := make([]byte, pumpBufferSize)
		dead := false
		for {
			n, rerr := j.stdout.Read(buf)
			if n > 0 && !dead {
				if conn.writeBinary(buf[:n]) != nil {
					dead = true
					s.jobs.stop(spec.ID, false)
				}
			}
			if rerr != nil {
				break
			}
		}
		code := exitCode(j.cmd)
		s.jobs.finish(j, code)
		_ = conn.writeText(exitMessage(code))
		conn.close()
	}()
	for {
		op, data, err := conn.readMessage()
		if err != nil {
			break
		}
		switch op {
		case opBinary:
			j.writeStdin(data)
		case opText:
			var c control
			if json.Unmarshal(data, &c) != nil {
				continue
			}
			switch strings.ToLower(c.Type) {
			case "ping":
				_ = conn.writeText(`{"type":"pong"}`)
			case "close":
				s.jobs.stop(spec.ID, false)
			}
		}
	}
	// The app let go: the program ends with it.
	j.stdinMu.Lock()
	if j.stdin != nil {
		_ = j.stdin.Close()
	}
	j.stdinMu.Unlock()
	s.jobs.stop(spec.ID, false)
	select {
	case <-done:
	case <-time.After(stopGrace + 3*time.Second):
	}
}

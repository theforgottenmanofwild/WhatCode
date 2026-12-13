package jobs

import (
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strconv"
	"strings"
	"syscall"
	"time"

	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wire"
	"whatcode/terminal-server/internal/ws"
)

// StopAll ends every running job (the server is shutting down).
func (t *Table) StopAll() {
	t.mu.Lock()
	list := make([]*job, 0, len(t.jobs))
	for _, j := range t.jobs {
		list = append(list, j)
	}
	t.mu.Unlock()
	for _, j := range list {
		j.mu.Lock()
		if !j.exited && j.mode != "tracked" {
			shell.KillGroup(j.cmd, syscall.SIGKILL)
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

// ServeRun starts a headless job (an install): POST a Spec, get its number back. What it prints goes to its log.
func (t *Table) ServeRun(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	var spec Spec
	if err := json.NewDecoder(io.LimitReader(r.Body, 256<<10)).Decode(&spec); err != nil {
		http.Error(w, "bad body", http.StatusBadRequest)
		return
	}
	j, err := t.Start(spec, false)
	if err != nil {
		http.Error(w, err.Error(), jobStatusFor(err))
		return
	}
	wire.WriteJSON(w, map[string]any{"id": "job:" + j.spec.ID, "pid": j.pid, "startTicks": j.startTicks})
}

// ServeLog sends a part of a job's log: GET /jobs/log?id=job:x&offset=0&max=65536. The header X-Log-Size is the
// size of the log now, so the app can ask for more from there.
func (t *Table) ServeLog(w http.ResponseWriter, r *http.Request) {
	id := r.URL.Query().Get("id")
	if !strings.HasPrefix(id, "job:") {
		http.Error(w, "no log", http.StatusNotFound)
		return
	}
	t.mu.Lock()
	j := t.jobs[strings.TrimPrefix(id, "job:")]
	t.mu.Unlock()
	if j == nil || j.logPath == "" {
		http.Error(w, "no log", http.StatusNotFound)
		return
	}
	offset, _ := strconv.ParseInt(r.URL.Query().Get("offset"), 10, 64)
	max := int64(wire.ClampInt(r.URL.Query().Get("max"), 64<<10, 1, 1<<20))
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

// ServeWS runs a program with plain pipes and relays them over a WebSocket: the first message the app sends is the
// Spec as text; after that, binary messages go to the program's input and what it writes comes back as binary
// messages. The program ends when the connection does. Text messages from the server: started, exit, error.
func (t *Table) ServeWS(w http.ResponseWriter, r *http.Request) {
	conn, err := ws.Upgrade(w, r)
	if err != nil {
		return
	}
	defer conn.Close()
	_ = conn.SetReadDeadline(time.Now().Add(10 * time.Second))
	op, data, err := conn.ReadMessage()
	_ = conn.SetReadDeadline(time.Time{})
	fail := func(msg string) {
		b, _ := json.Marshal(map[string]any{"type": "error", "message": msg})
		_ = conn.WriteText(string(b))
	}
	if err != nil || op != ws.OpText {
		fail("the first message must be the job")
		return
	}
	var spec Spec
	if json.Unmarshal(data, &spec) != nil {
		fail("bad job")
		return
	}
	j, err := t.Start(spec, true)
	if err != nil {
		fail(err.Error())
		return
	}
	hello, _ := json.Marshal(map[string]any{"type": "started", "id": "job:" + spec.ID, "pid": j.pid, "startTicks": j.startTicks})
	_ = conn.WriteText(string(hello))

	done := make(chan struct{})
	go func() {
		defer close(done)
		buf := make([]byte, pumpBufferSize)
		dead := false
		for {
			n, rerr := j.stdout.Read(buf)
			if n > 0 && !dead {
				if conn.WriteBinary(buf[:n]) != nil {
					dead = true
					t.Stop(spec.ID, false)
				}
			}
			if rerr != nil {
				break
			}
		}
		code := shell.ExitCode(j.cmd)
		t.finish(j, code)
		_ = conn.WriteText(wire.ExitMessage(code))
		conn.Close()
	}()
	for {
		op, data, err := conn.ReadMessage()
		if err != nil {
			break
		}
		switch op {
		case ws.OpBinary:
			j.writeStdin(data)
		case ws.OpText:
			var c wire.Control
			if json.Unmarshal(data, &c) != nil {
				continue
			}
			switch strings.ToLower(c.Type) {
			case "ping":
				_ = conn.WriteText(`{"type":"pong"}`)
			case "close":
				t.Stop(spec.ID, false)
			}
		}
	}
	// The app let go: the program ends with it.
	j.stdinMu.Lock()
	if j.stdin != nil {
		_ = j.stdin.Close()
	}
	j.stdinMu.Unlock()
	t.Stop(spec.ID, false)
	select {
	case <-done:
	case <-time.After(stopGrace + 3*time.Second):
	}
}

package shell

import (
	"encoding/json"
	"net/http"
	"strconv"
	"strings"

	"whatcode/terminal-server/internal/wire"
	"whatcode/terminal-server/internal/ws"
)

// ServeWS is the terminal of one tab, over a WebSocket: /ws?session=<id>&cols=80&rows=24. The shell lives on when
// the connection drops; a client that comes back asks to continue from the offset it has received (see ring.go).
// Binary messages go to the shell's input and what it prints comes back as binary messages; the text messages are
// JSON: resize, ping and close from the app, hello, pong, exit and error from the server.
func (m *Manager) ServeWS(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	id := q.Get("session")
	if !wire.ValidID(id) {
		http.Error(w, "bad session id", http.StatusBadRequest)
		return
	}
	cols := wire.ClampInt(q.Get("cols"), 80, 1, 1000)
	rows := wire.ClampInt(q.Get("rows"), 24, 1, 1000)
	offset, offErr := strconv.ParseUint(q.Get("offset"), 10, 64)
	conn, err := ws.Upgrade(w, r)
	if err != nil {
		return
	}
	login := q.Get("login") != "0"
	sess, created, err := m.getOrCreate(id, spawnOpts{Cols: cols, Rows: rows, Cwd: q.Get("cwd"), Shell: q.Get("shell"), Login: login})
	if err != nil {
		msg, _ := json.Marshal(map[string]any{"type": "error", "message": err.Error()})
		_ = conn.WriteText(string(msg))
		conn.Close()
		return
	}
	if err := sess.attach(conn, created, cols, rows, offset, offErr == nil); err != nil {
		conn.Close()
		return
	}
	defer func() {
		sess.detach(conn)
		conn.Close()
	}()
	for {
		op, data, err := conn.ReadMessage()
		if err != nil {
			return
		}
		switch op {
		case ws.OpBinary:
			sess.input(data)
		case ws.OpText:
			var c wire.Control
			if json.Unmarshal(data, &c) != nil {
				continue
			}
			switch strings.ToLower(c.Type) {
			case "resize":
				if c.Cols >= 1 && c.Cols <= 1000 && c.Rows >= 1 && c.Rows <= 1000 {
					sess.resize(c.Cols, c.Rows)
				}
			case "ping":
				_ = conn.WriteText(`{"type":"pong"}`)
			case "close":
				sess.close()
				return
			}
		}
	}
}

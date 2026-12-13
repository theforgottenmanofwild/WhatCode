package gitview

import (
	"context"
	"encoding/json"
	"net/http"
	"strings"
	"sync"

	"whatcode/terminal-server/internal/wire"
	"whatcode/terminal-server/internal/ws"
)

// ServeWS is the git view of /git: it runs git for the app over a WebSocket of its own. The app sends one JSON request per message,
//
//	{"id":1,"op":"run","cwd":"/some/repo","args":["status","--porcelain=v2"],"stdin":"","timeout":120}
//
// and gets one JSON answer with the same id: {"id":1,"ok":true,"exit":0,"out":"...","err":"..."} when git ran (a
// non-zero exit is still "ok": the app decides what it means), or {"id":1,"ok":false,"code":"nogit","error":"..."}
// when it could not be run at all. Closing the connection stops what is running. Only the git subcommands in
// allowedGit are run, and git never asks a question: there is no terminal for it to ask on. A request may carry
// "user" and "pass", which git gets when it asks for a name or a password, and "stream":true, which sends what git
// prints on its error output (its progress) as log messages before the answer.
//
// Other requests: "probe" says whether git is installed and which version; "install" runs `pkg install -y git`
// (and openssh with "ssh":true) and sends {"id":n,"type":"log","text":"..."} messages with what it prints before the
// final answer. When that fails, the package lists are brought up to date and it is tried once more: a Termux that
// was just installed often cannot install anything before that.
func (g *Git) ServeWS(w http.ResponseWriter, r *http.Request) {
	conn, err := ws.Upgrade(w, r)
	if err != nil {
		return
	}
	release := g.live.Hold()
	ctx, cancel := context.WithCancel(context.Background())
	var wg sync.WaitGroup
	defer func() {
		cancel()
		wg.Wait()
		release()
		conn.Close()
	}()
	send := func(b []byte) error { return conn.Write(ws.OpText, b) }
	for {
		op, data, err := conn.ReadMessage()
		if err != nil {
			return
		}
		if op != ws.OpText {
			continue
		}
		g.live.Touch()
		var c wire.Control
		if json.Unmarshal(data, &c) == nil && strings.EqualFold(c.Type, "ping") {
			_ = conn.WriteText(`{"type":"pong"}`)
			continue
		}
		var req gitRequest
		if err := json.Unmarshal(data, &req); err != nil {
			_ = send(wire.EncodeReply(0, nil, wire.Fail("bad", "Not a request")))
			continue
		}
		wg.Add(1)
		go func() {
			defer wg.Done()
			switch strings.ToLower(req.Op) {
			case "probe":
				_ = send(wire.EncodeReply(req.ID, g.probeGit(), nil))
			case "install":
				bad := g.installGit(ctx, req.ID, req.SSH, send)
				_ = send(wire.EncodeReply(req.ID, nil, bad))
			case "state":
				out, bad := g.gitState(ctx, req)
				_ = send(wire.EncodeReply(req.ID, out, bad))
			case "run":
				raw, bad := g.runGit(ctx, req, func(text string) {
					_ = send(wire.MustJSON(map[string]any{"id": req.ID, "type": "log", "text": text}))
				})
				if bad != nil {
					_ = send(wire.EncodeReply(req.ID, nil, bad))
					return
				}
				var m map[string]any
				_ = json.Unmarshal(raw, &m)
				_ = send(wire.EncodeReply(req.ID, m, nil))
			default:
				_ = send(wire.EncodeReply(req.ID, nil, wire.Fail("bad", "Unknown request")))
			}
		}()
	}
}

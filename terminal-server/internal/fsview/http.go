package fsview

import (
	"encoding/json"
	"net/http"
	"strings"

	"whatcode/terminal-server/internal/wire"
	"whatcode/terminal-server/internal/ws"
)

// Live is what the file view needs from the server: to say that it is in use, and to keep the server from exiting
// while a view is open.
type Live interface {
	Touch()
	Hold() (release func())
}

// ServeWS serves the file view of /fs: one WebSocket per view, one JSON request per message.
func (c Config) ServeWS(w http.ResponseWriter, r *http.Request) {
	conn, err := ws.Upgrade(w, r)
	if err != nil {
		return
	}
	release := c.live.Hold()
	defer func() {
		release()
		conn.Close()
	}()
	for {
		op, data, err := conn.ReadMessage()
		if err != nil {
			return
		}
		if op != ws.OpText {
			continue
		}
		c.live.Touch()
		var ctl wire.Control
		if json.Unmarshal(data, &ctl) == nil && strings.EqualFold(ctl.Type, "ping") {
			_ = conn.WriteText(`{"type":"pong"}`)
			continue
		}
		if err := conn.Write(ws.OpText, c.answer(data)); err != nil {
			return
		}
	}
}

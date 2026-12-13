// Package ws is a small WebSocket (RFC 6455) server side: the handshake, frames, fragmented messages, ping, pong and
// close. The server only talks to the app on the same phone, so this is all that is needed and nothing is imported.
package ws

import (
	"bufio"
	"crypto/sha1"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"net/http"
	"strings"
	"sync"
	"time"
)

const wsGUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

// The opcodes of the frames the server reads and writes.
const (
	OpCont   = 0x0
	OpText   = 0x1
	OpBinary = 0x2
	OpClose  = 0x8
	OpPing   = 0x9
	OpPong   = 0xA
)

const (
	maxFramePayload = 4 << 20
	maxMessage      = 4 << 20
	writeTimeout    = 3 * time.Second
)

var (
	errProtocol = errors.New("websocket: protocol error")
	errTooBig   = errors.New("websocket: message too big")
)

// Conn is one WebSocket connection, taken over from an HTTP request by Upgrade. Writes may come from several
// goroutines; reading is for one.
type Conn struct {
	c      net.Conn
	br     *bufio.Reader
	wmu    sync.Mutex
	closed bool
}

func headerHas(h http.Header, name, token string) bool {
	for _, v := range h.Values(name) {
		for _, part := range strings.Split(v, ",") {
			if strings.EqualFold(strings.TrimSpace(part), token) {
				return true
			}
		}
	}
	return false
}

func acceptKey(key string) string {
	sum := sha1.Sum([]byte(key + wsGUID))
	return base64.StdEncoding.EncodeToString(sum[:])
}

// Upgrade answers a WebSocket handshake and takes the connection over.
func Upgrade(w http.ResponseWriter, r *http.Request) (*Conn, error) {
	if r.Method != http.MethodGet || !headerHas(r.Header, "Connection", "upgrade") || !headerHas(r.Header, "Upgrade", "websocket") {
		http.Error(w, "websocket upgrade required", http.StatusBadRequest)
		return nil, errProtocol
	}
	if r.Header.Get("Sec-WebSocket-Version") != "13" {
		w.Header().Set("Sec-WebSocket-Version", "13")
		http.Error(w, "unsupported version", http.StatusBadRequest)
		return nil, errProtocol
	}
	key := r.Header.Get("Sec-WebSocket-Key")
	if key == "" {
		http.Error(w, "missing key", http.StatusBadRequest)
		return nil, errProtocol
	}
	hj, ok := w.(http.Hijacker)
	if !ok {
		http.Error(w, "cannot take over the connection", http.StatusInternalServerError)
		return nil, errProtocol
	}
	c, rw, err := hj.Hijack()
	if err != nil {
		return nil, err
	}
	resp := "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n"
	_ = c.SetWriteDeadline(time.Now().Add(writeTimeout))
	if _, err := c.Write([]byte(resp)); err != nil {
		c.Close()
		return nil, err
	}
	_ = c.SetWriteDeadline(time.Time{})
	return &Conn{c: c, br: rw.Reader}, nil
}

func (c *Conn) readFrame() (fin bool, op byte, payload []byte, err error) {
	var h [2]byte
	if _, err = io.ReadFull(c.br, h[:]); err != nil {
		return
	}
	fin = h[0]&0x80 != 0
	if h[0]&0x70 != 0 {
		err = errProtocol
		return
	}
	op = h[0] & 0x0f
	masked := h[1]&0x80 != 0
	n := uint64(h[1] & 0x7f)
	switch n {
	case 126:
		var b [2]byte
		if _, err = io.ReadFull(c.br, b[:]); err != nil {
			return
		}
		n = uint64(binary.BigEndian.Uint16(b[:]))
	case 127:
		var b [8]byte
		if _, err = io.ReadFull(c.br, b[:]); err != nil {
			return
		}
		n = binary.BigEndian.Uint64(b[:])
	}
	if op >= OpClose && (!fin || n > 125) {
		err = errProtocol
		return
	}
	if n > maxFramePayload {
		err = errTooBig
		return
	}
	if !masked {
		err = errProtocol
		return
	}
	var mask [4]byte
	if _, err = io.ReadFull(c.br, mask[:]); err != nil {
		return
	}
	payload = make([]byte, n)
	if _, err = io.ReadFull(c.br, payload); err != nil {
		return
	}
	for i := range payload {
		payload[i] ^= mask[i&3]
	}
	return
}

// readMessage returns the next text or binary message. Ping, pong and close are handled here; a close ends with io.EOF.
func (c *Conn) ReadMessage() (op byte, data []byte, err error) {
	var msg []byte
	var msgOp byte
	started := false
	for {
		fin, o, p, e := c.readFrame()
		if e != nil {
			return 0, nil, e
		}
		switch o {
		case OpPing:
			if e := c.Write(OpPong, p); e != nil {
				return 0, nil, e
			}
			continue
		case OpPong:
			continue
		case OpClose:
			_ = c.Write(OpClose, p)
			return 0, nil, io.EOF
		case OpText, OpBinary:
			if started {
				return 0, nil, errProtocol
			}
			started = true
			msgOp = o
			msg = append(msg[:0], p...)
		case OpCont:
			if !started {
				return 0, nil, errProtocol
			}
			if len(msg)+len(p) > maxMessage {
				return 0, nil, errTooBig
			}
			msg = append(msg, p...)
		default:
			return 0, nil, errProtocol
		}
		if fin {
			return msgOp, msg, nil
		}
	}
}

func (c *Conn) Write(op byte, payload []byte) error {
	c.wmu.Lock()
	defer c.wmu.Unlock()
	if c.closed {
		return net.ErrClosed
	}
	var head [10]byte
	head[0] = 0x80 | op
	n := len(payload)
	hl := 2
	switch {
	case n < 126:
		head[1] = byte(n)
	case n <= 0xffff:
		head[1] = 126
		binary.BigEndian.PutUint16(head[2:], uint16(n))
		hl = 4
	default:
		head[1] = 127
		binary.BigEndian.PutUint64(head[2:], uint64(n))
		hl = 10
	}
	_ = c.c.SetWriteDeadline(time.Now().Add(writeTimeout))
	if _, err := c.c.Write(head[:hl]); err != nil {
		return err
	}
	if n > 0 {
		if _, err := c.c.Write(payload); err != nil {
			return err
		}
	}
	return nil
}

func (c *Conn) WriteBinary(p []byte) error { return c.Write(OpBinary, p) }
func (c *Conn) WriteText(s string) error   { return c.Write(OpText, []byte(s)) }

// close sends a close frame once and drops the connection.
func (c *Conn) Close() {
	c.wmu.Lock()
	if c.closed {
		c.wmu.Unlock()
		return
	}
	_ = c.c.SetWriteDeadline(time.Now().Add(time.Second))
	_, _ = c.c.Write([]byte{0x80 | OpClose, 0})
	c.closed = true
	c.wmu.Unlock()
	_ = c.c.Close()
}

// SetReadDeadline limits how long the next read may wait; the zero time takes the limit away.
func (c *Conn) SetReadDeadline(t time.Time) error { return c.c.SetReadDeadline(t) }

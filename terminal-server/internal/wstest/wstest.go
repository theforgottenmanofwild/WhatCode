// Package wstest is a WebSocket client for the tests of the views of the server. It does not use the server's own
// WebSocket code, so a mistake there cannot hide behind the same mistake here.
package wstest

import (
	"bufio"
	"bytes"
	"crypto/rand"
	"crypto/sha1"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// The opcodes of the frames the tests send and read.
const (
	OpCont   = 0x0
	OpText   = 0x1
	OpBinary = 0x2
	OpClose  = 0x8
	OpPing   = 0x9
	OpPong   = 0xA
)

// Client is one open connection to a test server.
type Client struct {
	T    *testing.T
	Conn net.Conn
	BR   *bufio.Reader
	Got  bytes.Buffer     // binary data received so far
	Text []map[string]any // text messages received so far
}

// MaskedFrame builds a frame the way a client sends it.
func MaskedFrame(fin bool, op byte, payload []byte) []byte {
	var b bytes.Buffer
	first := op
	if fin {
		first |= 0x80
	}
	b.WriteByte(first)
	n := len(payload)
	switch {
	case n < 126:
		b.WriteByte(0x80 | byte(n))
	case n <= 0xffff:
		b.WriteByte(0x80 | 126)
		b.Write([]byte{byte(n >> 8), byte(n)})
	default:
		b.WriteByte(0x80 | 127)
		for i := 7; i >= 0; i-- {
			b.WriteByte(byte(uint64(n) >> (8 * uint(i))))
		}
	}
	mask := []byte{1, 2, 3, 4}
	b.Write(mask)
	for i, c := range payload {
		b.WriteByte(c ^ mask[i&3])
	}
	return b.Bytes()
}

func acceptKey(key string) string {
	sum := sha1.Sum([]byte(key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
	return base64.StdEncoding.EncodeToString(sum[:])
}

// Dial opens a WebSocket at target, such as "/fs?token=...", and returns the status of the handshake; the client is
// nil unless it was a 101.
func Dial(t *testing.T, ts *httptest.Server, target string, headers map[string]string) (*Client, int) {
	t.Helper()
	c, err := net.Dial("tcp", strings.TrimPrefix(ts.URL, "http://"))
	if err != nil {
		t.Fatal(err)
	}
	keyBytes := make([]byte, 16)
	rand.Read(keyBytes)
	key := base64.StdEncoding.EncodeToString(keyBytes)
	var req strings.Builder
	fmt.Fprintf(&req, "GET %s HTTP/1.1\r\nHost: %s\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n", target, strings.TrimPrefix(ts.URL, "http://"), key)
	for k, v := range headers {
		fmt.Fprintf(&req, "%s: %s\r\n", k, v)
	}
	req.WriteString("\r\n")
	c.Write([]byte(req.String()))
	br := bufio.NewReader(c)
	resp, err := http.ReadResponse(br, nil)
	if err != nil {
		t.Fatal(err)
	}
	if resp.StatusCode != 101 {
		resp.Body.Close()
		c.Close()
		return nil, resp.StatusCode
	}
	if resp.Header.Get("Sec-WebSocket-Accept") != acceptKey(key) {
		t.Fatal("wrong accept key")
	}
	cl := &Client{T: t, Conn: c, BR: br}
	t.Cleanup(func() { c.Close() })
	return cl, 101
}

// Send sends one frame.
func (c *Client) Send(op byte, payload []byte) {
	c.Conn.Write(MaskedFrame(true, op, payload))
}

// TypeText sends s as binary input.
func (c *Client) TypeText(s string) { c.Send(OpBinary, []byte(s)) }

// Control sends v as a JSON text message.
func (c *Client) Control(v map[string]any) {
	b, _ := json.Marshal(v)
	c.Send(OpText, b)
}

// Next reads one frame (server frames are never masked).
func (c *Client) Next(d time.Duration) (op byte, payload []byte, err error) {
	c.Conn.SetReadDeadline(time.Now().Add(d))
	var h [2]byte
	if _, err = io.ReadFull(c.BR, h[:]); err != nil {
		return
	}
	op = h[0] & 0x0f
	n := int(h[1] & 0x7f)
	if n == 126 {
		var b [2]byte
		io.ReadFull(c.BR, b[:])
		n = int(b[0])<<8 | int(b[1])
	} else if n == 127 {
		var b [8]byte
		io.ReadFull(c.BR, b[:])
		n = 0
		for _, x := range b {
			n = n<<8 | int(x)
		}
	}
	payload = make([]byte, n)
	_, err = io.ReadFull(c.BR, payload)
	return
}

// WaitFor reads until the binary output holds want and returns the whole output so far.
func (c *Client) WaitFor(want string) string {
	c.T.Helper()
	deadline := time.Now().Add(8 * time.Second)
	for !strings.Contains(c.Got.String(), want) {
		if time.Now().After(deadline) {
			c.T.Fatalf("timed out waiting for %q; got %q", want, c.Got.String())
		}
		op, p, err := c.Next(time.Until(deadline))
		if err != nil {
			c.T.Fatalf("waiting for %q: %v; got %q", want, err, c.Got.String())
		}
		switch op {
		case OpBinary:
			c.Got.Write(p)
		case OpText:
			var m map[string]any
			json.Unmarshal(p, &m)
			c.Text = append(c.Text, m)
		}
	}
	return c.Got.String()
}

// Hello reads until the server's hello message and returns it.
func (c *Client) Hello() map[string]any {
	c.T.Helper()
	for _, m := range c.Text {
		if m["type"] == "hello" {
			return m
		}
	}
	for i := 0; i < 20; i++ {
		op, p, err := c.Next(5 * time.Second)
		if err != nil {
			c.T.Fatal(err)
		}
		if op == OpText {
			var m map[string]any
			json.Unmarshal(p, &m)
			c.Text = append(c.Text, m)
			if m["type"] == "hello" {
				return m
			}
		} else if op == OpBinary {
			c.Got.Write(p)
		}
	}
	c.T.Fatal("no hello")
	return nil
}

// WaitText reads until a text message of the given type has come and returns it.
func (c *Client) WaitText(typ string) map[string]any {
	c.T.Helper()
	deadline := time.Now().Add(8 * time.Second)
	for time.Now().Before(deadline) {
		for _, m := range c.Text {
			if m["type"] == typ {
				return m
			}
		}
		op, p, err := c.Next(time.Until(deadline))
		if err != nil {
			break
		}
		switch op {
		case OpBinary:
			c.Got.Write(p)
		case OpText:
			var m map[string]any
			json.Unmarshal(p, &m)
			c.Text = append(c.Text, m)
		}
	}
	c.T.Fatalf("no %q message; got %v", typ, c.Text)
	return nil
}

package main

import (
	"bufio"
	"bytes"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
	"time"
)

const testToken = "0123456789abcdef-test-token"

func testServer(t *testing.T) (*Server, *httptest.Server) {
	t.Helper()
	home := t.TempDir()
	mgr := newManager(append(os.Environ(), "HOME="+home, "ENV=", "PS1=$ "))
	srv := newServer(testToken, 0, mgr)
	ts := httptest.NewServer(srv.handler())
	t.Cleanup(func() {
		mgr.closeAll()
		ts.Close()
	})
	return srv, ts
}

type client struct {
	t    *testing.T
	c    net.Conn
	br   *bufio.Reader
	got  bytes.Buffer // binary data received so far
	text []map[string]any
}

// dial opens a WebSocket and returns the status of the handshake; the client is nil unless it was a 101.
func dial(t *testing.T, ts *httptest.Server, query string, headers map[string]string) (*client, int) {
	t.Helper()
	return dialPath(t, ts, "/ws?"+query, headers)
}

// dialPath is dial for any address of the server, such as "/fs?token=...".
func dialPath(t *testing.T, ts *httptest.Server, target string, headers map[string]string) (*client, int) {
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
	cl := &client{t: t, c: c, br: br}
	t.Cleanup(func() { c.Close() })
	return cl, 101
}

func (c *client) send(op byte, payload []byte) {
	c.c.Write(maskedFrame(true, op, payload))
}

func (c *client) typeText(s string) { c.send(opBinary, []byte(s)) }

func (c *client) control(v map[string]any) {
	b, _ := json.Marshal(v)
	c.send(opText, b)
}

// next reads one frame (server frames are never masked).
func (c *client) next(d time.Duration) (op byte, payload []byte, err error) {
	c.c.SetReadDeadline(time.Now().Add(d))
	var h [2]byte
	if _, err = io.ReadFull(c.br, h[:]); err != nil {
		return
	}
	op = h[0] & 0x0f
	n := int(h[1] & 0x7f)
	if n == 126 {
		var b [2]byte
		io.ReadFull(c.br, b[:])
		n = int(b[0])<<8 | int(b[1])
	} else if n == 127 {
		var b [8]byte
		io.ReadFull(c.br, b[:])
		n = 0
		for _, x := range b {
			n = n<<8 | int(x)
		}
	}
	payload = make([]byte, n)
	_, err = io.ReadFull(c.br, payload)
	return
}

// waitFor reads until the binary output holds [want] and returns the whole output so far.
func (c *client) waitFor(want string) string {
	c.t.Helper()
	deadline := time.Now().Add(8 * time.Second)
	for !strings.Contains(c.got.String(), want) {
		if time.Now().After(deadline) {
			c.t.Fatalf("timed out waiting for %q; got %q", want, c.got.String())
		}
		op, p, err := c.next(time.Until(deadline))
		if err != nil {
			c.t.Fatalf("waiting for %q: %v; got %q", want, err, c.got.String())
		}
		switch op {
		case opBinary:
			c.got.Write(p)
		case opText:
			var m map[string]any
			json.Unmarshal(p, &m)
			c.text = append(c.text, m)
		}
	}
	return c.got.String()
}

func (c *client) hello() map[string]any {
	c.t.Helper()
	for _, m := range c.text {
		if m["type"] == "hello" {
			return m
		}
	}
	for i := 0; i < 20; i++ {
		op, p, err := c.next(5 * time.Second)
		if err != nil {
			c.t.Fatal(err)
		}
		if op == opText {
			var m map[string]any
			json.Unmarshal(p, &m)
			c.text = append(c.text, m)
			if m["type"] == "hello" {
				return m
			}
		} else if op == opBinary {
			c.got.Write(p)
		}
	}
	c.t.Fatal("no hello")
	return nil
}

func q(id string, extra string) string {
	return "token=" + testToken + "&session=" + id + "&login=0&cols=80&rows=24" + extra
}

func TestRefusesARequestWithoutTheToken(t *testing.T) {
	_, ts := testServer(t)
	for _, query := range []string{"session=a", "token=wrong&session=a", "token=&session=a"} {
		if _, code := dial(t, ts, query, nil); code != 403 {
			t.Errorf("%q: status %d", query, code)
		}
	}
}

func TestRefusesAWebPageOrigin(t *testing.T) {
	_, ts := testServer(t)
	if _, code := dial(t, ts, q("a", ""), map[string]string{"Origin": "https://evil.example"}); code != 403 {
		t.Errorf("status %d", code)
	}
	if cl, code := dial(t, ts, q("a", ""), map[string]string{"Origin": "app://whatcode"}); code != 101 {
		t.Errorf("app origin refused: %d", code)
	} else {
		cl.c.Close()
	}
}

func TestRefusesAnotherHostName(t *testing.T) {
	_, ts := testServer(t)
	req, _ := http.NewRequest("GET", ts.URL+"/status?token="+testToken, nil)
	req.Host = "evil.example"
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	if resp.StatusCode != 403 {
		t.Fatalf("status %d", resp.StatusCode)
	}
}

func TestRefusesABadSessionId(t *testing.T) {
	_, ts := testServer(t)
	for _, id := range []string{"", "a/b", "a b", strings.Repeat("x", 65)} {
		if _, code := dial(t, ts, "token="+testToken+"&session="+id, nil); code != 400 {
			t.Errorf("%q: status %d", id, code)
		}
	}
}

func TestShellRunsCommandsOnARealTerminal(t *testing.T) {
	_, ts := testServer(t)
	c, code := dial(t, ts, q("s1", ""), nil)
	if code != 101 {
		t.Fatal(code)
	}
	if h := c.hello(); h["created"] != true || h["replay"] != replayFull {
		t.Fatalf("hello %v", h)
	}
	c.typeText("echo hello-$((1+2))\n")
	c.waitFor("hello-3")
	c.typeText("test -t 0 && echo istty-yes\n")
	c.waitFor("istty-yes")
}

func TestShellGetsTheTerminalEnvironment(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("env", ""), nil)
	c.typeText("echo T=$TERM C=$COLORTERM\n")
	c.waitFor("T=xterm-256color C=truecolor")
}

func TestStartsInTheFolderAskedFor(t *testing.T) {
	_, ts := testServer(t)
	dir := t.TempDir()
	c, _ := dial(t, ts, q("cwd", "&cwd="+dir), nil)
	c.typeText("pwd\n")
	c.waitFor(dir)
}

func TestResizeReachesTheTerminal(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("rz", ""), nil)
	c.typeText("stty size\n")
	c.waitFor("24 80")
	c.control(map[string]any{"type": "resize", "cols": 100, "rows": 30})
	time.Sleep(100 * time.Millisecond)
	c.typeText("stty size\n")
	c.waitFor("30 100")
}

func TestPingIsAnswered(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("pg", ""), nil)
	c.hello()
	c.control(map[string]any{"type": "ping"})
	for i := 0; i < 10; i++ {
		op, p, err := c.next(5 * time.Second)
		if err != nil {
			t.Fatal(err)
		}
		if op == opText && strings.Contains(string(p), "pong") {
			return
		}
	}
	t.Fatal("no pong")
}

func TestASessionSurvivesAClosedConnectionAndReplaysOnlyWhatWasMissed(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("keep", ""), nil)
	c1.hello()
	c1.typeText("echo first-$((20+1))\n")
	c1.waitFor("first-21") // only the output has it: the typed command is echoed unevaluated
	seen := uint64(c1.got.Len())
	c1.c.Close()

	// Meanwhile the shell prints more, with nobody connected.
	c2, _ := dial(t, ts, q("keep", ""), nil)
	c2.hello() // takes the first connection's place; discard
	c2.typeText("echo second-marker\n")
	c2.waitFor("second-marker")
	c2.c.Close()
	time.Sleep(100 * time.Millisecond)

	c3, code := dial(t, ts, q("keep", fmt.Sprintf("&offset=%d", seen)), nil)
	if code != 101 {
		t.Fatal(code)
	}
	h := c3.hello()
	if h["created"] != false || h["replay"] != replayPartial || uint64(h["offset"].(float64)) != seen {
		t.Fatalf("hello %v", h)
	}
	c3.waitFor("second-marker")
	if strings.Contains(c3.got.String(), "first-21") {
		t.Fatalf("the replay repeated what the client already had: %q", c3.got.String())
	}
}

func TestAClientThatHasEverythingGetsNoReplay(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("none", ""), nil)
	c1.typeText("echo done-marker\n")
	c1.waitFor("done-marker")
	time.Sleep(200 * time.Millisecond)
	// Read what else has arrived so the count is exact.
	for {
		op, p, err := c1.next(300 * time.Millisecond)
		if err != nil {
			break
		}
		if op == opBinary {
			c1.got.Write(p)
		}
	}
	seen := c1.got.Len()
	c1.c.Close()
	time.Sleep(100 * time.Millisecond)
	c2, _ := dial(t, ts, q("none", fmt.Sprintf("&offset=%d", seen)), nil)
	if h := c2.hello(); h["replay"] != replayNone {
		t.Fatalf("hello %v", h)
	}
}

func TestAFreshClientGetsEverythingHeld(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("full", ""), nil)
	c1.typeText("echo old-marker\n")
	c1.waitFor("old-marker")
	c1.c.Close()
	time.Sleep(100 * time.Millisecond)
	c2, _ := dial(t, ts, q("full", ""), nil)
	if h := c2.hello(); h["replay"] != replayFull || h["created"] != false {
		t.Fatalf("hello %v", h)
	}
	c2.waitFor("old-marker")
}

func TestASecondClientTakesTheSessionOver(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("two", ""), nil)
	c1.hello()
	c2, _ := dial(t, ts, q("two", ""), nil)
	c2.hello()
	c2.typeText("echo from-two\n")
	c2.waitFor("from-two")
	deadline := time.Now().Add(3 * time.Second)
	for {
		if _, _, err := c1.next(time.Until(deadline)); err != nil {
			if time.Now().After(deadline) {
				t.Fatal("the first client was not dropped")
			}
			return
		}
	}
}

func TestCloseEndsTheSession(t *testing.T) {
	srv, ts := testServer(t)
	c, _ := dial(t, ts, q("bye", ""), nil)
	c.hello()
	c.control(map[string]any{"type": "close"})
	deadline := time.Now().Add(3 * time.Second)
	for srv.mgr.count() != 0 {
		if time.Now().After(deadline) {
			t.Fatal("session still there")
		}
		time.Sleep(20 * time.Millisecond)
	}
	c2, _ := dial(t, ts, q("bye", ""), nil)
	if h := c2.hello(); h["created"] != true {
		t.Fatalf("hello %v", h)
	}
}

func TestShellExitIsReported(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("exit", ""), nil)
	c.hello()
	c.typeText("exit 7\n")
	deadline := time.Now().Add(8 * time.Second)
	for {
		op, p, err := c.next(time.Until(deadline))
		if err != nil {
			t.Fatal("no exit message:", err)
		}
		if op == opText && strings.Contains(string(p), `"exit"`) {
			var m map[string]any
			json.Unmarshal(p, &m)
			if m["code"].(float64) != 7 {
				t.Fatalf("code %v", m["code"])
			}
			return
		}
	}
}

func TestStatusConfigAndCloseAll(t *testing.T) {
	srv, ts := testServer(t)
	c, _ := dial(t, ts, q("st", ""), nil)
	c.hello()
	get := func(path, method, body string) map[string]any {
		req, _ := http.NewRequest(method, ts.URL+path+"?token="+testToken, strings.NewReader(body))
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != 200 {
			t.Fatalf("%s: status %d", path, resp.StatusCode)
		}
		var m map[string]any
		json.NewDecoder(resp.Body).Decode(&m)
		return m
	}
	if m := get("/status", "GET", ""); m["sessions"].(float64) != 1 || m["version"] != version {
		t.Fatalf("status %v", m)
	}
	if m := get("/config", "POST", `{"keepSeconds":300}`); m["keepSeconds"].(float64) != 300 {
		t.Fatalf("config %v", m)
	}
	if srv.mgr.keepSecs.Load() != 300 {
		t.Fatal("keep not stored")
	}
	if m := get("/close-all", "POST", ""); m["closed"].(float64) != 1 {
		t.Fatalf("close-all %v", m)
	}
	if srv.mgr.count() != 0 {
		t.Fatal("sessions left")
	}
}

func TestSessionsNobodyReturnsToAreClosedAfterTheKeepTime(t *testing.T) {
	srv, ts := testServer(t)
	now := time.Now()
	srv.mgr.now = func() time.Time { return now }
	srv.mgr.keepSecs.Store(60)
	c, _ := dial(t, ts, q("late", ""), nil)
	c.hello()
	c.c.Close()
	time.Sleep(200 * time.Millisecond) // the server notices the drop
	now = now.Add(30 * time.Second)
	srv.mgr.reap(0)
	if srv.mgr.count() != 1 {
		t.Fatal("closed too early")
	}
	now = now.Add(40 * time.Second)
	srv.mgr.reap(0)
	deadline := time.Now().Add(3 * time.Second)
	for srv.mgr.count() != 0 {
		if time.Now().After(deadline) {
			t.Fatal("still there after the keep time")
		}
		time.Sleep(20 * time.Millisecond)
	}
}

func TestKeepForEverNeverClosesASession(t *testing.T) {
	srv, ts := testServer(t)
	now := time.Now()
	srv.mgr.now = func() time.Time { return now }
	c, _ := dial(t, ts, q("always", ""), nil)
	c.hello()
	c.c.Close()
	time.Sleep(200 * time.Millisecond)
	now = now.Add(48 * time.Hour)
	srv.mgr.reap(0)
	if srv.mgr.count() != 1 {
		t.Fatal("closed although the keep time is for ever")
	}
}

func TestServerExitsAfterBeingIdleForLong(t *testing.T) {
	mgr := newManager(os.Environ())
	now := time.Now()
	mgr.now = func() time.Time { return now }
	mgr.lastActive = now
	if mgr.reap(10 * time.Minute) {
		t.Fatal("exited at once")
	}
	now = now.Add(11 * time.Minute)
	if !mgr.reap(10 * time.Minute) {
		t.Fatal("did not exit after the idle time")
	}
	if mgr.reap(0) {
		t.Fatal("idle 0 must mean never")
	}
}

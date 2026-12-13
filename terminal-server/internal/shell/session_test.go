package shell

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
	"time"

	"whatcode/terminal-server/internal/wstest"
)

// testServer serves the terminal of a manager whose shells start in an empty home folder.
func testServer(t *testing.T) (*Manager, *httptest.Server) {
	t.Helper()
	home := t.TempDir()
	mgr := NewManager(append(os.Environ(), "HOME="+home, "ENV=", "PS1=$ "))
	mux := http.NewServeMux()
	mux.HandleFunc("/ws", mgr.ServeWS)
	ts := httptest.NewServer(mux)
	t.Cleanup(func() {
		mgr.CloseAll()
		ts.Close()
	})
	return mgr, ts
}

// dial opens the terminal of a session; query is the part of the address after the question mark.
func dial(t *testing.T, ts *httptest.Server, query string, headers map[string]string) (*wstest.Client, int) {
	t.Helper()
	return wstest.Dial(t, ts, "/ws?"+query, headers)
}

func q(id string, extra string) string {
	return "session=" + id + "&login=0&cols=80&rows=24" + extra
}

func TestRefusesABadSessionId(t *testing.T) {
	_, ts := testServer(t)
	for _, id := range []string{"", "a/b", "a b", strings.Repeat("x", 65)} {
		if _, code := dial(t, ts, "session="+id, nil); code != 400 {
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
	if h := c.Hello(); h["created"] != true || h["replay"] != replayFull {
		t.Fatalf("hello %v", h)
	}
	c.TypeText("echo hello-$((1+2))\n")
	c.WaitFor("hello-3")
	c.TypeText("test -t 0 && echo istty-yes\n")
	c.WaitFor("istty-yes")
}

func TestShellGetsTheTerminalEnvironment(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("env", ""), nil)
	c.TypeText("echo T=$TERM C=$COLORTERM\n")
	c.WaitFor("T=xterm-256color C=truecolor")
}

func TestStartsInTheFolderAskedFor(t *testing.T) {
	_, ts := testServer(t)
	dir := t.TempDir()
	c, _ := dial(t, ts, q("cwd", "&cwd="+dir), nil)
	c.TypeText("pwd\n")
	c.WaitFor(dir)
}

func TestResizeReachesTheTerminal(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("rz", ""), nil)
	c.TypeText("stty size\n")
	c.WaitFor("24 80")
	c.Control(map[string]any{"type": "resize", "cols": 100, "rows": 30})
	time.Sleep(100 * time.Millisecond)
	c.TypeText("stty size\n")
	c.WaitFor("30 100")
}

func TestPingIsAnswered(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("pg", ""), nil)
	c.Hello()
	c.Control(map[string]any{"type": "ping"})
	for i := 0; i < 10; i++ {
		op, p, err := c.Next(5 * time.Second)
		if err != nil {
			t.Fatal(err)
		}
		if op == wstest.OpText && strings.Contains(string(p), "pong") {
			return
		}
	}
	t.Fatal("no pong")
}

func TestASessionSurvivesAClosedConnectionAndReplaysOnlyWhatWasMissed(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("keep", ""), nil)
	c1.Hello()
	c1.TypeText("echo first-$((20+1))\n")
	c1.WaitFor("first-21") // only the output has it: the typed command is echoed unevaluated
	seen := uint64(c1.Got.Len())
	c1.Conn.Close()

	// Meanwhile the shell prints more, with nobody connected.
	c2, _ := dial(t, ts, q("keep", ""), nil)
	c2.Hello() // takes the first connection's place; discard
	c2.TypeText("echo second-marker\n")
	c2.WaitFor("second-marker")
	c2.Conn.Close()
	time.Sleep(100 * time.Millisecond)

	c3, code := dial(t, ts, q("keep", fmt.Sprintf("&offset=%d", seen)), nil)
	if code != 101 {
		t.Fatal(code)
	}
	h := c3.Hello()
	if h["created"] != false || h["replay"] != replayPartial || uint64(h["offset"].(float64)) != seen {
		t.Fatalf("hello %v", h)
	}
	c3.WaitFor("second-marker")
	if strings.Contains(c3.Got.String(), "first-21") {
		t.Fatalf("the replay repeated what the client already had: %q", c3.Got.String())
	}
}

func TestAClientThatHasEverythingGetsNoReplay(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("none", ""), nil)
	c1.TypeText("echo done-marker\n")
	c1.WaitFor("done-marker")
	time.Sleep(200 * time.Millisecond)
	// Read what else has arrived so the count is exact.
	for {
		op, p, err := c1.Next(300 * time.Millisecond)
		if err != nil {
			break
		}
		if op == wstest.OpBinary {
			c1.Got.Write(p)
		}
	}
	seen := c1.Got.Len()
	c1.Conn.Close()
	time.Sleep(100 * time.Millisecond)
	c2, _ := dial(t, ts, q("none", fmt.Sprintf("&offset=%d", seen)), nil)
	if h := c2.Hello(); h["replay"] != replayNone {
		t.Fatalf("hello %v", h)
	}
}

func TestAFreshClientGetsEverythingHeld(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("full", ""), nil)
	c1.TypeText("echo old-marker\n")
	c1.WaitFor("old-marker")
	c1.Conn.Close()
	time.Sleep(100 * time.Millisecond)
	c2, _ := dial(t, ts, q("full", ""), nil)
	if h := c2.Hello(); h["replay"] != replayFull || h["created"] != false {
		t.Fatalf("hello %v", h)
	}
	c2.WaitFor("old-marker")
}

func TestASecondClientTakesTheSessionOver(t *testing.T) {
	_, ts := testServer(t)
	c1, _ := dial(t, ts, q("two", ""), nil)
	c1.Hello()
	c2, _ := dial(t, ts, q("two", ""), nil)
	c2.Hello()
	c2.TypeText("echo from-two\n")
	c2.WaitFor("from-two")
	deadline := time.Now().Add(3 * time.Second)
	for {
		if _, _, err := c1.Next(time.Until(deadline)); err != nil {
			if time.Now().After(deadline) {
				t.Fatal("the first client was not dropped")
			}
			return
		}
	}
}

func TestCloseEndsTheSession(t *testing.T) {
	mgr, ts := testServer(t)
	c, _ := dial(t, ts, q("bye", ""), nil)
	c.Hello()
	c.Control(map[string]any{"type": "close"})
	deadline := time.Now().Add(3 * time.Second)
	for mgr.Count() != 0 {
		if time.Now().After(deadline) {
			t.Fatal("session still there")
		}
		time.Sleep(20 * time.Millisecond)
	}
	c2, _ := dial(t, ts, q("bye", ""), nil)
	if h := c2.Hello(); h["created"] != true {
		t.Fatalf("hello %v", h)
	}
}

func TestShellExitIsReported(t *testing.T) {
	_, ts := testServer(t)
	c, _ := dial(t, ts, q("exit", ""), nil)
	c.Hello()
	c.TypeText("exit 7\n")
	deadline := time.Now().Add(8 * time.Second)
	for {
		op, p, err := c.Next(time.Until(deadline))
		if err != nil {
			t.Fatal("no exit message:", err)
		}
		if op == wstest.OpText && strings.Contains(string(p), `"exit"`) {
			var m map[string]any
			json.Unmarshal(p, &m)
			if m["code"].(float64) != 7 {
				t.Fatalf("code %v", m["code"])
			}
			return
		}
	}
}

func TestSessionsNobodyReturnsToAreClosedAfterTheKeepTime(t *testing.T) {
	mgr, ts := testServer(t)
	now := time.Now()
	mgr.now = func() time.Time { return now }
	mgr.KeepSecs.Store(60)
	c, _ := dial(t, ts, q("late", ""), nil)
	c.Hello()
	c.Conn.Close()
	time.Sleep(200 * time.Millisecond) // the server notices the drop
	now = now.Add(30 * time.Second)
	mgr.Reap(0)
	if mgr.Count() != 1 {
		t.Fatal("closed too early")
	}
	now = now.Add(40 * time.Second)
	mgr.Reap(0)
	deadline := time.Now().Add(3 * time.Second)
	for mgr.Count() != 0 {
		if time.Now().After(deadline) {
			t.Fatal("still there after the keep time")
		}
		time.Sleep(20 * time.Millisecond)
	}
}

func TestKeepForEverNeverClosesASession(t *testing.T) {
	mgr, ts := testServer(t)
	now := time.Now()
	mgr.now = func() time.Time { return now }
	c, _ := dial(t, ts, q("always", ""), nil)
	c.Hello()
	c.Conn.Close()
	time.Sleep(200 * time.Millisecond)
	now = now.Add(48 * time.Hour)
	mgr.Reap(0)
	if mgr.Count() != 1 {
		t.Fatal("closed although the keep time is for ever")
	}
}

func TestServerExitsAfterBeingIdleForLong(t *testing.T) {
	mgr := NewManager(os.Environ())
	now := time.Now()
	mgr.now = func() time.Time { return now }
	mgr.lastActive = now
	if mgr.Reap(10 * time.Minute) {
		t.Fatal("exited at once")
	}
	now = now.Add(11 * time.Minute)
	if !mgr.Reap(10 * time.Minute) {
		t.Fatal("did not exit after the idle time")
	}
	if mgr.Reap(0) {
		t.Fatal("idle 0 must mean never")
	}
}

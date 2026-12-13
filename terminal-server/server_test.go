package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"

	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wstest"
)

const testToken = "0123456789abcdef-test-token"

func testServer(t *testing.T) (*Server, *httptest.Server) {
	t.Helper()
	home := t.TempDir()
	mgr := shell.NewManager(append(os.Environ(), "HOME="+home, "ENV=", "PS1=$ "))
	srv := newServer(testToken, 0, mgr)
	ts := httptest.NewServer(srv.handler())
	t.Cleanup(func() {
		mgr.CloseAll()
		ts.Close()
	})
	return srv, ts
}

func q(id string) string {
	return "token=" + testToken + "&session=" + id + "&login=0&cols=80&rows=24"
}

func TestRefusesARequestWithoutTheToken(t *testing.T) {
	_, ts := testServer(t)
	for _, target := range []string{
		"/ws?session=a", "/ws?token=wrong&session=a", "/ws?token=&session=a", "/fs", "/git", "/job",
	} {
		if c, code := wstest.Dial(t, ts, target, nil); c != nil || code != 403 {
			t.Errorf("%q: client=%v status %d", target, c, code)
		}
	}
	for _, path := range []string{"/status", "/jobs", "/jobs/run", "/jobs/stop", "/jobs/log", "/config", "/close-all", "/shutdown"} {
		resp, err := http.Get(ts.URL + path)
		if err != nil {
			t.Fatal(err)
		}
		resp.Body.Close()
		if resp.StatusCode != 403 {
			t.Errorf("%s: status %d", path, resp.StatusCode)
		}
	}
}

func TestRefusesAWebPageOrigin(t *testing.T) {
	_, ts := testServer(t)
	if _, code := wstest.Dial(t, ts, "/ws?"+q("a"), map[string]string{"Origin": "https://evil.example"}); code != 403 {
		t.Errorf("status %d", code)
	}
	if cl, code := wstest.Dial(t, ts, "/ws?"+q("a"), map[string]string{"Origin": "app://whatcode"}); code != 101 {
		t.Errorf("app origin refused: %d", code)
	} else {
		cl.Conn.Close()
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
	resp.Body.Close()
	if resp.StatusCode != 403 {
		t.Fatalf("status %d", resp.StatusCode)
	}
}

func TestStatusConfigAndCloseAll(t *testing.T) {
	srv, ts := testServer(t)
	c, _ := wstest.Dial(t, ts, "/ws?"+q("st"), nil)
	c.Hello()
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
	if srv.mgr.KeepSecs.Load() != 300 {
		t.Fatal("keep not stored")
	}
	if m := get("/close-all", "POST", ""); m["closed"].(float64) != 1 {
		t.Fatalf("close-all %v", m)
	}
	if srv.mgr.Count() != 0 {
		t.Fatal("sessions left")
	}
}

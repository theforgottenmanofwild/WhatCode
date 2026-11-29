package main

import (
	"bytes"
	"encoding/base64"
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// fsClient opens the file view of a test server whose Termux lives in a temporary folder, and returns a function that
// sends one request and gives the answer.
func fsClient(t *testing.T) (root string, ask func(req map[string]any) map[string]any, srv *Server) {
	t.Helper()
	srv, ts := testServer(t)
	root = t.TempDir()
	srv.fs = fsConfig{home: filepath.Join(root, "home"), prefix: filepath.Join(root, "usr"), tmp: filepath.Join(root, "usr", "tmp")}
	if err := os.MkdirAll(srv.fs.home, 0o755); err != nil {
		t.Fatal(err)
	}
	c, status := dialPath(t, ts, "/fs?token="+testToken, nil)
	if c == nil {
		t.Fatalf("handshake gave %d", status)
	}
	var id int64
	ask = func(req map[string]any) map[string]any {
		t.Helper()
		id++
		req["id"] = id
		c.control(req)
		for {
			op, payload, err := c.next(5 * time.Second)
			if err != nil {
				t.Fatalf("no answer: %v", err)
			}
			if op != opText {
				continue
			}
			var out map[string]any
			if err := json.Unmarshal(payload, &out); err != nil {
				t.Fatalf("bad answer %q", payload)
			}
			if out["type"] == "pong" {
				continue
			}
			if int64(out["id"].(float64)) != id {
				t.Fatalf("answer for %v, wanted %d", out["id"], id)
			}
			return out
		}
	}
	return root, ask, srv
}

func names(out map[string]any) []string {
	var list []string
	for _, e := range out["entries"].([]any) {
		list = append(list, e.(map[string]any)["name"].(string))
	}
	return list
}

func TestFileViewNeedsTheToken(t *testing.T) {
	_, ts := testServer(t)
	if c, status := dialPath(t, ts, "/fs", nil); c != nil || status != 403 {
		t.Fatalf("got %d, wanted 403", status)
	}
	if c, status := dialPath(t, ts, "/fs?token="+testToken, map[string]string{"Origin": "https://example.com"}); c != nil || status != 403 {
		t.Fatalf("a web page got %d, wanted 403", status)
	}
}

func TestInfoSaysWhereTermuxLives(t *testing.T) {
	root, ask, _ := fsClient(t)
	out := ask(map[string]any{"op": "info"})
	if out["ok"] != true || out["home"] != filepath.Join(root, "home") || out["prefix"] != filepath.Join(root, "usr") {
		t.Fatalf("info: %v", out)
	}
}

func TestListsAFolderWithKindsSizesAndLinks(t *testing.T) {
	root, ask, _ := fsClient(t)
	dir := filepath.Join(root, "home")
	os.Mkdir(filepath.Join(dir, "sub"), 0o755)
	os.WriteFile(filepath.Join(dir, "a.txt"), []byte("hello"), 0o640)
	os.Chmod(filepath.Join(dir, "a.txt"), 0o640) // the umask may have taken some away
	os.Symlink(filepath.Join(dir, "sub"), filepath.Join(dir, "to-sub"))
	os.Symlink(filepath.Join(dir, "a.txt"), filepath.Join(dir, "to-a"))
	os.Symlink(filepath.Join(dir, "nowhere"), filepath.Join(dir, "broken"))

	out := ask(map[string]any{"op": "list", "path": dir})
	if out["ok"] != true || out["truncated"] != false {
		t.Fatalf("list: %v", out)
	}
	byName := map[string]map[string]any{}
	for _, e := range out["entries"].([]any) {
		m := e.(map[string]any)
		byName[m["name"].(string)] = m
	}
	if len(byName) != 5 {
		t.Fatalf("entries: %v", names(out))
	}
	a := byName["a.txt"]
	if a["kind"] != "file" || a["size"].(float64) != 5 || a["mode"] != "rw-r-----" || a["modified"].(float64) <= 0 {
		t.Fatalf("a.txt: %v", a)
	}
	if byName["sub"]["kind"] != "dir" {
		t.Fatalf("sub: %v", byName["sub"])
	}
	if l := byName["to-sub"]; l["kind"] != "link" || l["targetKind"] != "dir" || l["target"] != filepath.Join(dir, "sub") {
		t.Fatalf("to-sub: %v", l)
	}
	if l := byName["to-a"]; l["kind"] != "link" || l["targetKind"] != "file" || l["size"].(float64) != 5 {
		t.Fatalf("to-a: %v", l)
	}
	if l := byName["broken"]; l["kind"] != "link" || l["targetKind"] != "missing" {
		t.Fatalf("broken: %v", l)
	}
}

func TestAnEmptyPathAndTildeMeanHome(t *testing.T) {
	root, ask, _ := fsClient(t)
	home := filepath.Join(root, "home")
	os.WriteFile(filepath.Join(home, "x"), nil, 0o600)
	os.Mkdir(filepath.Join(home, "d"), 0o700)
	os.WriteFile(filepath.Join(home, "d", "y"), nil, 0o600)
	for _, p := range []string{"", "~"} {
		out := ask(map[string]any{"op": "list", "path": p})
		if out["path"] != home || len(names(out)) != 2 {
			t.Fatalf("%q: %v", p, out)
		}
	}
	out := ask(map[string]any{"op": "list", "path": "~/d"})
	if out["path"] != filepath.Join(home, "d") || strings.Join(names(out), ",") != "y" {
		t.Fatalf("~/d: %v", out)
	}
}

func TestPathsAreCleanedAndMustBeAbsolute(t *testing.T) {
	root, ask, _ := fsClient(t)
	home := filepath.Join(root, "home")
	os.Mkdir(filepath.Join(home, "d"), 0o700)
	out := ask(map[string]any{"op": "list", "path": home + "/d/../d/./"})
	if out["ok"] != true || out["path"] != filepath.Join(home, "d") {
		t.Fatalf("cleaned: %v", out)
	}
	out = ask(map[string]any{"op": "list", "path": "relative/path"})
	if out["ok"] != false || out["code"] != "bad" {
		t.Fatalf("relative: %v", out)
	}
	out = ask(map[string]any{"op": "list", "path": "/a\x00b"})
	if out["ok"] != false || out["code"] != "bad" {
		t.Fatalf("nul: %v", out)
	}
}

func TestFailuresHaveACodeToWordForAPerson(t *testing.T) {
	root, ask, _ := fsClient(t)
	home := filepath.Join(root, "home")
	os.WriteFile(filepath.Join(home, "file"), []byte("x"), 0o600)
	cases := []struct {
		req  map[string]any
		code string
	}{
		{map[string]any{"op": "list", "path": filepath.Join(home, "nope")}, "missing"},
		{map[string]any{"op": "list", "path": filepath.Join(home, "file")}, "notdir"},
		{map[string]any{"op": "read", "path": home}, "isdir"},
		{map[string]any{"op": "read", "path": filepath.Join(home, "nope")}, "missing"},
		{map[string]any{"op": "stat", "path": filepath.Join(home, "nope")}, "missing"},
		{map[string]any{"op": "frobnicate"}, "bad"},
	}
	for _, c := range cases {
		out := ask(c.req)
		if out["ok"] != false || out["code"] != c.code || out["error"] == "" {
			t.Errorf("%v: got %v, wanted code %s", c.req, out, c.code)
		}
	}
}

func TestAnUnreadableFolderIsDenied(t *testing.T) {
	if os.Geteuid() == 0 {
		t.Skip("root can read everything")
	}
	root, ask, _ := fsClient(t)
	locked := filepath.Join(root, "home", "locked")
	os.Mkdir(locked, 0o000)
	t.Cleanup(func() { os.Chmod(locked, 0o700) })
	out := ask(map[string]any{"op": "list", "path": locked})
	if out["ok"] != false || out["code"] != "denied" {
		t.Fatalf("locked: %v", out)
	}
}

func TestStatDescribesOneEntry(t *testing.T) {
	root, ask, _ := fsClient(t)
	f := filepath.Join(root, "home", "note.md")
	os.WriteFile(f, []byte("12345678"), 0o644)
	os.Chmod(f, 0o644)
	out := ask(map[string]any{"op": "stat", "path": f})
	e := out["entry"].(map[string]any)
	if out["path"] != f || e["name"] != "note.md" || e["kind"] != "file" || e["size"].(float64) != 8 || e["mode"] != "rw-r--r--" {
		t.Fatalf("stat: %v", out)
	}
}

func decode(t *testing.T, out map[string]any) []byte {
	t.Helper()
	b, err := base64.StdEncoding.DecodeString(out["data"].(string))
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func TestReadsAFileInPieces(t *testing.T) {
	root, ask, _ := fsClient(t)
	f := filepath.Join(root, "home", "big.bin")
	content := bytes.Repeat([]byte("0123456789"), 100) // 1000 bytes
	os.WriteFile(f, content, 0o600)

	out := ask(map[string]any{"op": "read", "path": f, "offset": 0, "length": 400})
	if out["ok"] != true || out["size"].(float64) != 1000 || out["length"].(float64) != 400 || out["eof"] != false {
		t.Fatalf("first: %v", out)
	}
	if !bytes.Equal(decode(t, out), content[:400]) {
		t.Fatal("first piece differs")
	}
	out = ask(map[string]any{"op": "read", "path": f, "offset": 400, "length": 400})
	if out["eof"] != false || !bytes.Equal(decode(t, out), content[400:800]) {
		t.Fatalf("second: %v", out["eof"])
	}
	out = ask(map[string]any{"op": "read", "path": f, "offset": 800, "length": 400})
	if out["eof"] != true || out["length"].(float64) != 200 || !bytes.Equal(decode(t, out), content[800:]) {
		t.Fatalf("last: %v", out)
	}
	out = ask(map[string]any{"op": "read", "path": f, "offset": 5000})
	if out["ok"] != true || out["length"].(float64) != 0 || out["eof"] != true {
		t.Fatalf("past the end: %v", out)
	}
}

func TestReadDefaultsAndLimitsTheSizeOfAPiece(t *testing.T) {
	root, ask, _ := fsClient(t)
	f := filepath.Join(root, "home", "huge")
	os.WriteFile(f, make([]byte, 2<<20), 0o600)
	out := ask(map[string]any{"op": "read", "path": f})
	if out["length"].(float64) != defaultChunk || out["eof"] != false {
		t.Fatalf("default: %v", out["length"])
	}
	out = ask(map[string]any{"op": "read", "path": f, "length": 100 << 20})
	if out["length"].(float64) != maxChunk {
		t.Fatalf("limit: %v", out["length"])
	}
}

func TestReadsAnEmptyFileAndFollowsALink(t *testing.T) {
	root, ask, _ := fsClient(t)
	home := filepath.Join(root, "home")
	os.WriteFile(filepath.Join(home, "empty"), nil, 0o600)
	os.WriteFile(filepath.Join(home, "real"), []byte("via link"), 0o600)
	os.Symlink(filepath.Join(home, "real"), filepath.Join(home, "alias"))
	out := ask(map[string]any{"op": "read", "path": filepath.Join(home, "empty")})
	if out["ok"] != true || out["length"].(float64) != 0 || out["eof"] != true {
		t.Fatalf("empty: %v", out)
	}
	out = ask(map[string]any{"op": "read", "path": filepath.Join(home, "alias")})
	if string(decode(t, out)) != "via link" {
		t.Fatalf("link: %v", out)
	}
}

func TestRefusesToReadASpecialFile(t *testing.T) {
	root, ask, _ := fsClient(t)
	fifo := filepath.Join(root, "home", "pipe")
	if err := mkfifo(fifo); err != nil {
		t.Skip("no fifo here")
	}
	out := ask(map[string]any{"op": "read", "path": fifo})
	if out["ok"] != false || out["code"] != "special" {
		t.Fatalf("fifo: %v", out)
	}
}

func TestAHugeFolderIsCutShort(t *testing.T) {
	_, ask, srv := fsClient(t)
	dir := filepath.Join(srv.fs.home, "many")
	os.Mkdir(dir, 0o755)
	for i := 0; i < maxListEntries+50; i++ {
		os.WriteFile(filepath.Join(dir, "f"+strings.Repeat("0", 6)+itoa(i)), nil, 0o600)
	}
	out := ask(map[string]any{"op": "list", "path": dir})
	if out["ok"] != true || out["truncated"] != true || len(names(out)) != maxListEntries {
		t.Fatalf("many: truncated=%v n=%d", out["truncated"], len(names(out)))
	}
}

func TestOpenFileViewsKeepTheServerAlive(t *testing.T) {
	_, ask, srv := fsClient(t)
	ask(map[string]any{"op": "info"})
	if srv.mgr.fsOpen.Load() != 1 {
		t.Fatalf("fsOpen = %d", srv.mgr.fsOpen.Load())
	}
	later := srv.mgr.now().Add(2 * time.Hour)
	srv.mgr.now = func() time.Time { return later }
	if srv.mgr.reap(time.Minute) {
		t.Fatal("the server would exit while the file view is open")
	}
}

func TestFileViewPingIsAnswered(t *testing.T) {
	srv, ts := testServer(t)
	_ = srv
	c, _ := dialPath(t, ts, "/fs?token="+testToken, nil)
	c.control(map[string]any{"type": "ping"})
	_, payload, err := c.next(3 * time.Second)
	if err != nil || !strings.Contains(string(payload), "pong") {
		t.Fatalf("got %q, %v", payload, err)
	}
}

func TestModeStringShowsSpecialBits(t *testing.T) {
	cases := map[os.FileMode]string{
		0o755:                          "rwxr-xr-x",
		0o600:                          "rw-------",
		0o4755&^0o4000 | os.ModeSetuid: "rwsr-xr-x",
		0o1777&^0o1000 | os.ModeSticky: "rwxrwxrwt",
		0o2640&^0o2000 | os.ModeSetgid: "rw-r-S---",
	}
	for m, want := range cases {
		if got := modeString(m); got != want {
			t.Errorf("%v: got %s, wanted %s", m, got, want)
		}
	}
}

package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"testing"
	"time"
)

func shPath(t *testing.T) string {
	t.Helper()
	p, err := exec.LookPath("sh")
	if err != nil {
		t.Skip("no sh")
	}
	return p
}

func jobEnv() map[string]string { return map[string]string{"PATH": os.Getenv("PATH"), "FOO": "x"} }

func call(t *testing.T, ts *httptest.Server, method, path string, body any, token string) (int, []byte) {
	t.Helper()
	var rd io.Reader
	if body != nil {
		b, _ := json.Marshal(body)
		rd = bytes.NewReader(b)
	}
	req, _ := http.NewRequest(method, ts.URL+path, rd)
	if token != "" {
		req.Header.Set("X-WCTerm-Token", token)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	out, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, out
}

func listRows(t *testing.T, ts *httptest.Server) map[string]jobRow {
	t.Helper()
	code, b := call(t, ts, "GET", "/jobs", nil, testToken)
	if code != 200 {
		t.Fatalf("list: %d %s", code, b)
	}
	var v struct{ Processes []jobRow }
	if err := json.Unmarshal(b, &v); err != nil {
		t.Fatal(err)
	}
	m := map[string]jobRow{}
	for _, r := range v.Processes {
		m[r.ID] = r
	}
	return m
}

func waitRow(t *testing.T, ts *httptest.Server, id string, ok func(jobRow) bool) jobRow {
	t.Helper()
	deadline := time.Now().Add(8 * time.Second)
	for {
		r, found := listRows(t, ts)[id]
		if found && ok(r) {
			return r
		}
		if time.Now().After(deadline) {
			t.Fatalf("timed out waiting for %s; row %+v found=%v", id, r, found)
		}
		time.Sleep(30 * time.Millisecond)
	}
}

func sh(t *testing.T, id, script string) jobSpec {
	return jobSpec{ID: id, Kind: "install", Name: id, BelongsTo: "test", Argv: []string{shPath(t), "-c", script}, Env: jobEnv()}
}

func gone(pid int) bool {
	err := syscall.Kill(pid, 0)
	return err == syscall.ESRCH
}

func waitGone(t *testing.T, pid int) {
	t.Helper()
	deadline := time.Now().Add(6 * time.Second)
	for !gone(pid) {
		if time.Now().After(deadline) {
			t.Fatalf("process %d is still there", pid)
		}
		time.Sleep(30 * time.Millisecond)
	}
}

func TestJobEndpointsAreGuarded(t *testing.T) {
	_, ts := testServer(t)
	for _, p := range []string{"/jobs", "/jobs/run", "/jobs/stop?id=x", "/jobs/log?id=job:x"} {
		if code, _ := call(t, ts, "GET", p, nil, ""); code != 403 {
			t.Errorf("%s without token: %d", p, code)
		}
	}
	if _, code := dialPath(t, ts, "/job", nil); code != 403 {
		t.Errorf("/job without token: %d", code)
	}
	if _, code := dialPath(t, ts, "/job?token="+testToken, map[string]string{"Origin": "https://evil.example"}); code != 403 {
		t.Errorf("/job from a web page: %d", code)
	}
	if code, _ := call(t, ts, "GET", "/jobs/run", nil, testToken); code != 405 {
		t.Errorf("GET /jobs/run: %d", code)
	}
}

func TestAJobRunsWithItsOwnEnvironmentAndLogsBothOutputs(t *testing.T) {
	_, ts := testServer(t)
	spec := sh(t, "env1", `echo "out:$FOO:[$WCTERM_TOKEN]"; echo err >&2; pwd; exit 3`)
	spec.Cwd = t.TempDir()
	code, b := call(t, ts, "POST", "/jobs/run", spec, testToken)
	if code != 200 {
		t.Fatalf("run: %d %s", code, b)
	}
	r := waitRow(t, ts, "job:env1", func(r jobRow) bool { return r.Status == "exited" })
	if r.ExitCode != 3 || r.Kind != "install" || r.BelongsTo != "test" || !r.HasLog {
		t.Errorf("row: %+v", r)
	}
	_, logText := call(t, ts, "GET", "/jobs/log?id=job:env1", nil, testToken)
	s := string(logText)
	for _, want := range []string{"out:x:[]", "err", filepath.Base(spec.Cwd)} {
		if !strings.Contains(s, want) {
			t.Errorf("log lacks %q: %q", want, s)
		}
	}
}

func TestLogCanBeReadFromAnOffset(t *testing.T) {
	_, ts := testServer(t)
	call(t, ts, "POST", "/jobs/run", sh(t, "log1", `printf 0123456789`), testToken)
	waitRow(t, ts, "job:log1", func(r jobRow) bool { return r.Status == "exited" })
	req, _ := http.NewRequest("GET", ts.URL+"/jobs/log?id=job:log1&offset=4&max=3", nil)
	req.Header.Set("X-WCTerm-Token", testToken)
	resp, _ := http.DefaultClient.Do(req)
	b, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if string(b) != "456" || resp.Header.Get("X-Log-Size") != "10" {
		t.Errorf("got %q size %q", b, resp.Header.Get("X-Log-Size"))
	}
	if code, _ := call(t, ts, "GET", "/jobs/log?id=job:nope", nil, testToken); code != 404 {
		t.Errorf("unknown log: %d", code)
	}
	if code, _ := call(t, ts, "GET", "/jobs/log?id=../../etc/passwd", nil, testToken); code != 404 {
		t.Errorf("path in id: %d", code)
	}
}

func TestBadJobsAreRefused(t *testing.T) {
	_, ts := testServer(t)
	good := sh(t, "ok1", "true")
	cases := map[string]func(*jobSpec){
		"bad id":          func(s *jobSpec) { s.ID = "../x" },
		"bad kind":        func(s *jobSpec) { s.Kind = "shell" },
		"no command":      func(s *jobSpec) { s.Argv = nil },
		"relative":        func(s *jobSpec) { s.Argv = []string{"sh", "-c", "true"} },
		"not executable":  func(s *jobSpec) { s.Argv = []string{"/etc/hostname"} },
		"nul in argument": func(s *jobSpec) { s.Argv = append(s.Argv, "a\x00b") },
		"bad env name":    func(s *jobSpec) { s.Env = map[string]string{"A=B": "c"} },
		"missing folder":  func(s *jobSpec) { s.Cwd = "/no/such/folder" },
		"relative folder": func(s *jobSpec) { s.Cwd = "tmp" },
		"negative lease":  func(s *jobSpec) { s.Lease = -1 },
	}
	for name, mutate := range cases {
		spec := good
		spec.Argv = append([]string(nil), good.Argv...)
		mutate(&spec)
		if code, _ := call(t, ts, "POST", "/jobs/run", spec, testToken); code != 400 {
			t.Errorf("%s: %d", name, code)
		}
	}
}

func TestARunningJobIdCannotBeUsedTwice(t *testing.T) {
	_, ts := testServer(t)
	if code, _ := call(t, ts, "POST", "/jobs/run", sh(t, "dup", "sleep 30"), testToken); code != 200 {
		t.Fatal(code)
	}
	if code, _ := call(t, ts, "POST", "/jobs/run", sh(t, "dup", "sleep 30"), testToken); code != 409 {
		t.Errorf("second start: %d", code)
	}
	call(t, ts, "POST", "/jobs/stop?id=job:dup&force=1", nil, testToken)
	waitRow(t, ts, "job:dup", func(r jobRow) bool { return r.Status == "exited" })
	if code, _ := call(t, ts, "POST", "/jobs/run", sh(t, "dup", "true"), testToken); code != 200 {
		t.Errorf("start after it ended: %d", code)
	}
}

func TestStoppingEndsTheWholeProcessGroup(t *testing.T) {
	_, ts := testServer(t)
	pidFile := filepath.Join(t.TempDir(), "child.pid")
	call(t, ts, "POST", "/jobs/run", sh(t, "grp", "sleep 60 & echo $! > "+pidFile+"; wait"), testToken)
	var child int
	deadline := time.Now().Add(5 * time.Second)
	for child == 0 && time.Now().Before(deadline) {
		if b, err := os.ReadFile(pidFile); err == nil {
			child, _ = strconv.Atoi(strings.TrimSpace(string(b)))
		}
		time.Sleep(20 * time.Millisecond)
	}
	if child == 0 || gone(child) {
		t.Fatal("the child did not start")
	}
	code, b := call(t, ts, "POST", "/jobs/stop?id=job:grp", nil, testToken)
	if code != 200 || !strings.Contains(string(b), `"found":true`) {
		t.Fatalf("stop: %d %s", code, b)
	}
	waitRow(t, ts, "job:grp", func(r jobRow) bool { return r.Status == "exited" })
	waitGone(t, child)
}

func TestAProgramThatIgnoresTheRequestIsKilledAfterTheGraceTime(t *testing.T) {
	_, ts := testServer(t)
	call(t, ts, "POST", "/jobs/run", sh(t, "stubborn", `trap '' TERM; while true; do sleep 1; done`), testToken)
	waitRow(t, ts, "job:stubborn", func(r jobRow) bool { return r.Status == "running" && r.Pid > 0 })
	time.Sleep(300 * time.Millisecond)
	call(t, ts, "POST", "/jobs/stop?id=job:stubborn", nil, testToken)
	time.Sleep(500 * time.Millisecond)
	if r := listRows(t, ts)["job:stubborn"]; r.Status != "running" {
		t.Fatalf("it should still run during the grace time: %+v", r)
	}
	r := waitRow(t, ts, "job:stubborn", func(r jobRow) bool { return r.Status == "exited" })
	if r.ExitCode != 128+int(syscall.SIGKILL) {
		t.Errorf("exit %d", r.ExitCode)
	}
}

func TestForceStopEndsAtOnce(t *testing.T) {
	_, ts := testServer(t)
	call(t, ts, "POST", "/jobs/run", sh(t, "f1", `trap '' TERM; sleep 60`), testToken)
	waitRow(t, ts, "job:f1", func(r jobRow) bool { return r.Pid > 0 })
	time.Sleep(200 * time.Millisecond)
	call(t, ts, "POST", "/jobs/stop?id=job:f1&force=1", nil, testToken)
	waitRow(t, ts, "job:f1", func(r jobRow) bool { return r.Status == "exited" })
}

func TestStoppingSomethingThatEndedOrIsUnknownSignalsNothing(t *testing.T) {
	_, ts := testServer(t)
	call(t, ts, "POST", "/jobs/run", sh(t, "short", "true"), testToken)
	waitRow(t, ts, "job:short", func(r jobRow) bool { return r.Status == "exited" })
	for _, id := range []string{"job:short", "job:never", "session:never"} {
		code, b := call(t, ts, "POST", "/jobs/stop?id="+id, nil, testToken)
		if code != 200 || !strings.Contains(string(b), `"found":false`) {
			t.Errorf("%s: %d %s", id, code, b)
		}
	}
	for _, id := range []string{"server", "1234", ""} {
		if code, _ := call(t, ts, "POST", "/jobs/stop?id="+id, nil, testToken); code != 400 {
			t.Errorf("%q: %d", id, code)
		}
	}
}

func TestAJobWithALeaseEndsWhenTheAppIsNotHeardFrom(t *testing.T) {
	srv, ts := testServer(t)
	spec := sh(t, "lease", "sleep 60")
	spec.Lease = 5
	call(t, ts, "POST", "/jobs/run", spec, testToken)
	waitRow(t, ts, "job:lease", func(r jobRow) bool { return r.Pid > 0 })
	srv.jobs.reap()
	if r := listRows(t, ts)["job:lease"]; r.Status != "running" {
		t.Fatalf("it ended too soon: %+v", r)
	}
	srv.jobs.now = func() time.Time { return time.Now().Add(10 * time.Second) }
	srv.jobs.reap()
	waitRow(t, ts, "job:lease", func(r jobRow) bool { return r.Status == "exited" })
}

func TestFinishedJobsAreForgottenAfterAWhile(t *testing.T) {
	srv, ts := testServer(t)
	call(t, ts, "POST", "/jobs/run", sh(t, "old", "true"), testToken)
	waitRow(t, ts, "job:old", func(r jobRow) bool { return r.Status == "exited" })
	srv.jobs.now = func() time.Time { return time.Now().Add(finishedKeep + time.Minute) }
	srv.jobs.reap()
	if _, found := listRows(t, ts)["job:old"]; found {
		t.Error("still listed")
	}
}

func TestARunningJobKeepsTheServerAlive(t *testing.T) {
	srv, ts := testServer(t)
	call(t, ts, "POST", "/jobs/run", sh(t, "keep", "sleep 60"), testToken)
	waitRow(t, ts, "job:keep", func(r jobRow) bool { return r.Pid > 0 })
	srv.mgr.lastActive = time.Now().Add(-time.Hour)
	if srv.mgr.reap(time.Minute) {
		t.Error("the server would exit under a running job")
	}
	call(t, ts, "POST", "/jobs/stop?id=job:keep&force=1", nil, testToken)
	waitRow(t, ts, "job:keep", func(r jobRow) bool { return r.Status == "exited" })
	srv.mgr.lastActive = time.Now().Add(-time.Hour)
	if !srv.mgr.reap(time.Minute) {
		t.Error("the server should be able to exit now")
	}
}

func startStdio(t *testing.T, ts *httptest.Server, spec jobSpec) *client {
	t.Helper()
	c, code := dialPath(t, ts, "/job?token="+testToken, nil)
	if c == nil {
		t.Fatalf("handshake: %d", code)
	}
	c.control(map[string]any{"id": spec.ID, "kind": spec.Kind, "name": spec.Name, "argv": spec.Argv, "env": spec.Env, "cwd": spec.Cwd})
	return c
}

func (c *client) waitText(typ string) map[string]any {
	c.t.Helper()
	deadline := time.Now().Add(8 * time.Second)
	for time.Now().Before(deadline) {
		for _, m := range c.text {
			if m["type"] == typ {
				return m
			}
		}
		op, p, err := c.next(time.Until(deadline))
		if err != nil {
			break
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
	c.t.Fatalf("no %q message; got %v", typ, c.text)
	return nil
}

func TestAProgramIsRelayedOverPlainPipesAndKeepsStderrInItsLog(t *testing.T) {
	_, ts := testServer(t)
	spec := sh(t, "relay", `echo ready >&2; cat`)
	spec.Kind = "lsp"
	c := startStdio(t, ts, spec)
	started := c.waitText("started")
	if started["id"] != "job:relay" || started["pid"].(float64) <= 0 {
		t.Errorf("started: %v", started)
	}
	c.typeText("Content-Length: 2\r\n\r\n{}")
	c.waitFor("Content-Length: 2\r\n\r\n{}")
	_, logText := call(t, ts, "GET", "/jobs/log?id=job:relay", nil, testToken)
	if !strings.Contains(string(logText), "ready") {
		t.Errorf("log %q", logText)
	}
	if strings.Contains(c.got.String(), "ready") {
		t.Error("stderr leaked into the stream")
	}
}

func TestAStdioProgramEndsWhenTheConnectionDrops(t *testing.T) {
	_, ts := testServer(t)
	spec := sh(t, "drop", `echo $$ > `+filepath.Join(t.TempDir(), "x")+`; sleep 60 & wait`)
	spec.Kind = "lsp"
	c := startStdio(t, ts, spec)
	pid := int(c.waitText("started")["pid"].(float64))
	row := waitRow(t, ts, "job:drop", func(r jobRow) bool { return r.Pid == pid && r.Kind == "lsp" })
	if row.Status != "running" {
		t.Fatal(row)
	}
	c.c.Close()
	waitRow(t, ts, "job:drop", func(r jobRow) bool { return r.Status == "exited" })
	waitGone(t, pid)
}

func TestAStdioProgramReportsItsExit(t *testing.T) {
	_, ts := testServer(t)
	spec := sh(t, "bye", `echo hi; exit 7`)
	spec.Kind = "lsp"
	c := startStdio(t, ts, spec)
	exit := c.waitText("exit")
	if exit["code"].(float64) != 7 {
		t.Errorf("exit: %v", exit)
	}
	if !strings.Contains(c.got.String(), "hi") {
		t.Errorf("output %q", c.got.String())
	}
}

func TestAStdioJobWithABadSpecGetsAnError(t *testing.T) {
	_, ts := testServer(t)
	spec := sh(t, "bad", "true")
	spec.Argv = []string{"relative"}
	c := startStdio(t, ts, spec)
	if m := c.waitText("error"); m["message"] == "" {
		t.Errorf("no message: %v", m)
	}
}

func TestTheListHoldsTheServerSessionsAndTrackedCommands(t *testing.T) {
	srv, ts := testServer(t)
	rows := listRows(t, ts)
	self := rows["server"]
	if self.Kind != "terminal-server" || self.Pid != os.Getpid() || self.StartTicks == 0 {
		t.Errorf("server row %+v", self)
	}
	c, code := dial(t, ts, q("s1", "&shell=/bin/sh"), nil)
	if c == nil {
		t.Fatal(code)
	}
	c.hello()
	row := waitRow(t, ts, "session:s1", func(r jobRow) bool { return r.Pid > 0 })
	if row.Kind != "terminal" || row.Busy || row.Status != "running" {
		t.Errorf("session row %+v", row)
	}
	c.typeText("sleep 30\n")
	waitRow(t, ts, "session:s1", func(r jobRow) bool { return r.Busy })

	cmd := exec.CommandContext(context.Background(), shPath(t), "-c", "sleep 30")
	startGroup(context.Background(), cmd)
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	done := srv.jobs.track("git status", "/work/p", cmd)
	var tracked jobRow
	for id, r := range listRows(t, ts) {
		if strings.HasPrefix(id, "job:git-") {
			tracked = r
		}
	}
	if tracked.Kind != "job" || tracked.Name != "git status" || tracked.BelongsTo != "/work/p" || tracked.Pid != cmd.Process.Pid {
		t.Errorf("tracked row %+v", tracked)
	}
	if code, _ := call(t, ts, "POST", "/jobs/stop?id="+tracked.ID+"&force=1", nil, testToken); code != 200 {
		t.Error(code)
	}
	cmd.Wait()
	done()
	if code, b := call(t, ts, "POST", "/jobs/stop?id=session:s1&force=1", nil, testToken); code != 200 || !strings.Contains(string(b), `"found":true`) {
		t.Errorf("stop session: %d %s", code, b)
	}
	deadline := time.Now().Add(5 * time.Second)
	for srv.mgr.count() != 0 && time.Now().Before(deadline) {
		time.Sleep(30 * time.Millisecond)
	}
	if srv.mgr.count() != 0 {
		t.Error("the session is still there")
	}
}

func TestTheLogStopsGrowingAtItsLimit(t *testing.T) {
	f, err := os.Create(filepath.Join(t.TempDir(), "log"))
	if err != nil {
		t.Fatal(err)
	}
	l := &cappedFile{f: f}
	chunk := bytes.Repeat([]byte("x"), 1<<20)
	for i := 0; i < 6; i++ {
		if n, err := l.Write(chunk); n != len(chunk) || err != nil {
			t.Fatalf("write %d: %d %v", i, n, err)
		}
	}
	l.close()
	st, _ := os.Stat(f.Name())
	if st.Size() < jobLogCap || st.Size() > jobLogCap+200 {
		t.Errorf("size %d", st.Size())
	}
}

func TestProcStartTicksIdentifiesAProcess(t *testing.T) {
	a := procStartTicks(os.Getpid())
	if a == 0 {
		t.Skip("no /proc here")
	}
	if procStartTicks(os.Getpid()) != a {
		t.Error("not stable")
	}
	if procStartTicks(1<<22+12345) != 0 {
		t.Error("a process that is not there has a start time")
	}
	if procRssKb(os.Getpid()) <= 0 {
		t.Error("no memory read")
	}
}

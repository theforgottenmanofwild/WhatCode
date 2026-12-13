package gitview

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"whatcode/terminal-server/internal/wire"
	"whatcode/terminal-server/internal/wstest"
)

// noLive stands in for the server, which a test of the git view does not need.
type noLive struct{}

func (noLive) Touch()       {}
func (noLive) Hold() func() { return func() {} }

// resolve is what the file view does for the server: only an absolute path is a folder.
func resolve(p string) (string, *wire.Failure) {
	if !filepath.IsAbs(p) {
		return "", wire.Fail("bad", "The path must start with /")
	}
	return filepath.Clean(p), nil
}

// gitServer serves the git view with the environment of the test process.
func gitServer(t *testing.T) (*Git, *httptest.Server) {
	t.Helper()
	g := New(os.Environ(), resolve, func(string, string, *exec.Cmd) func() { return func() {} }, noLive{})
	mux := http.NewServeMux()
	mux.HandleFunc("/git", g.ServeWS)
	ts := httptest.NewServer(mux)
	t.Cleanup(ts.Close)
	return g, ts
}

// gitClient opens the git view and returns a function that sends one request and returns its final answer; log
// messages that come first are collected in the second result.
func gitClient(t *testing.T) (ask func(req map[string]any) (map[string]any, string), g *Git) {
	t.Helper()
	g, ts := gitServer(t)
	c, status := wstest.Dial(t, ts, "/git", nil)
	if c == nil {
		t.Fatalf("git view refused: %d", status)
	}
	next := int64(0)
	return func(req map[string]any) (map[string]any, string) {
		t.Helper()
		next++
		req["id"] = next
		c.Control(req)
		var logs strings.Builder
		for {
			op, payload, err := c.Next(30 * time.Second)
			if err != nil {
				t.Fatal(err)
			}
			if op != wstest.OpText {
				continue
			}
			var m map[string]any
			if json.Unmarshal(payload, &m) != nil {
				t.Fatalf("not JSON: %s", payload)
			}
			if m["type"] == "log" {
				logs.WriteString(m["text"].(string))
				continue
			}
			if id, _ := m["id"].(float64); int64(id) == next {
				return m, logs.String()
			}
		}
	}, g
}

func needGit(t *testing.T) {
	t.Helper()
	if _, err := exec.LookPath("git"); err != nil {
		t.Skip("git is not installed here")
	}
}

func TestGitRunsACommandInAFolder(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	dir := t.TempDir()
	r, _ := ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"init", "-b", "main"}})
	if r["ok"] != true || r["exit"] != float64(0) {
		t.Fatalf("init: %v", r)
	}
	r, _ = ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"status", "--porcelain=v2", "--branch"}})
	if r["ok"] != true || !strings.Contains(r["out"].(string), "# branch.head main") {
		t.Fatalf("status: %v", r)
	}
}

func TestGitAFailingCommandIsStillAnAnswer(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	r, _ := ask(map[string]any{"op": "run", "cwd": t.TempDir(), "args": []string{"log"}})
	if r["ok"] != true || r["exit"] == float64(0) || r["err"] == "" {
		t.Fatalf("log outside a repository: %v", r)
	}
}

func TestGitRefusesWhatIsNotOnTheList(t *testing.T) {
	ask, _ := gitClient(t)
	for _, args := range [][]string{{"daemon"}, {"-c", "core.pager=sh", "log"}, {}, {"--exec-path"}, {"instaweb"}} {
		r, _ := ask(map[string]any{"op": "run", "cwd": t.TempDir(), "args": args})
		if r["ok"] != false || r["code"] != "bad" {
			t.Fatalf("%v was not refused: %v", args, r)
		}
	}
}

func TestGitNeedsAFolderThatExists(t *testing.T) {
	ask, _ := gitClient(t)
	r, _ := ask(map[string]any{"op": "run", "cwd": filepath.Join(t.TempDir(), "gone"), "args": []string{"status"}})
	if r["ok"] != false || r["code"] != "nocwd" {
		t.Fatalf("missing folder: %v", r)
	}
	r, _ = ask(map[string]any{"op": "run", "cwd": "relative/path", "args": []string{"status"}})
	if r["ok"] != false || r["code"] != "bad" {
		t.Fatalf("relative folder: %v", r)
	}
}

func TestGitFeedsStandardInput(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	dir := t.TempDir()
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"init", "-b", "main"}})
	os.WriteFile(filepath.Join(dir, "a.txt"), []byte("hi\n"), 0o644)
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"add", "a.txt"}})
	r, _ := ask(map[string]any{
		"op": "run", "cwd": dir, "stdin": "A message\n\nWith a body\n",
		"args": []string{"-c", "user.name=T", "commit", "-F", "-"},
	})
	// "-c" first is refused; the real call sets the identity through the environment-free config.
	if r["ok"] != false {
		t.Fatalf("a leading -c must be refused: %v", r)
	}
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"config", "user.name", "T"}})
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"config", "user.email", "t@example.com"}})
	r, _ = ask(map[string]any{"op": "run", "cwd": dir, "stdin": "A message\n\nWith a body\n", "args": []string{"commit", "-F", "-"}})
	if r["exit"] != float64(0) {
		t.Fatalf("commit: %v", r)
	}
	r, _ = ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"log", "--format=%B"}})
	if !strings.Contains(r["out"].(string), "With a body") {
		t.Fatalf("log: %v", r)
	}
}

func TestGitStopsACommandThatRunsTooLong(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	dir := t.TempDir()
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"init", "-b", "main"}})
	// A credential helper that sleeps holds `credential fill` for ever; the timeout of 1 second ends it.
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"config", "credential.helper", "!sleep 30; true"}})
	start := time.Now()
	r, _ := ask(map[string]any{
		"op": "run", "cwd": dir, "timeout": 1, "stdin": "protocol=https\nhost=example.com\n\n",
		"args": []string{"credential", "fill"},
	})
	if time.Since(start) > 10*time.Second || r["timedOut"] != true {
		t.Fatalf("not stopped in time (%v): %v", time.Since(start), r)
	}
}

func TestGitCutsTooMuchOutput(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	dir := t.TempDir()
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"init", "-b", "main"}})
	os.WriteFile(filepath.Join(dir, "big.txt"), []byte(strings.Repeat("0123456789\n", 20000)), 0o644)
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"add", "big.txt"}})
	r, _ := ask(map[string]any{"op": "run", "cwd": dir, "maxBytes": 1000, "args": []string{"diff", "--cached"}})
	if r["truncated"] != true || len(r["out"].(string)) > 1000 {
		t.Fatalf("not cut: truncated=%v len=%d", r["truncated"], len(r["out"].(string)))
	}
}

func TestGitProbeSaysWhetherGitIsThere(t *testing.T) {
	ask, _ := gitClient(t)
	r, _ := ask(map[string]any{"op": "probe"})
	if r["ok"] != true {
		t.Fatalf("probe: %v", r)
	}
	_, have := exec.LookPath("git")
	if (r["installed"] == true) != (have == nil) {
		t.Fatalf("installed=%v but LookPath says %v", r["installed"], have)
	}
}

func TestGitInstallNeedsPkg(t *testing.T) {
	ask, g := gitClient(t)
	// A server whose environment has no pkg cannot install anything, and says so.
	g.env = []string{"PREFIX=" + t.TempDir(), "HOME=" + t.TempDir(), "PATH=/nonexistent"}
	r, _ := ask(map[string]any{"op": "install"})
	if r["ok"] != false || r["code"] != "nopkg" {
		t.Fatalf("install: %v", r)
	}
}

func TestGitInstallStreamsWhatPkgPrints(t *testing.T) {
	ask, g := gitClient(t)
	prefix := t.TempDir()
	os.MkdirAll(filepath.Join(prefix, "bin"), 0o755)
	// A stand-in pkg that prints two lines and then "installs" a git program.
	script := "#!/bin/sh\necho 'Reading package lists...'\necho \"args: $*\"\nprintf '#!/bin/sh\\necho git version 9.9\\n' > \"" +
		filepath.Join(prefix, "bin", "git") + "\"\nchmod +x \"" + filepath.Join(prefix, "bin", "git") + "\"\n"
	os.WriteFile(filepath.Join(prefix, "bin", "pkg"), []byte(script), 0o755)
	g.env = []string{"PREFIX=" + prefix, "HOME=" + t.TempDir(), "PATH=" + filepath.Join(prefix, "bin") + ":/usr/bin:/bin"}
	r, logs := ask(map[string]any{"op": "install"})
	if r["ok"] != true {
		t.Fatalf("install: %v (log %q)", r, logs)
	}
	if !strings.Contains(logs, "Reading package lists") || !strings.Contains(logs, "args: install -y") {
		t.Fatalf("log: %q", logs)
	}
	p, _ := ask(map[string]any{"op": "probe"})
	if p["installed"] != true {
		t.Fatalf("probe after install: %v", p)
	}
}

func TestGitInstallUpdatesTheListsAndTriesAgain(t *testing.T) {
	ask, g := gitClient(t)
	prefix := t.TempDir()
	bin := filepath.Join(prefix, "bin")
	os.MkdirAll(bin, 0o755)
	updated := filepath.Join(prefix, "updated")
	git := filepath.Join(bin, "git")
	// pkg fails until apt-get update has run.
	pkg := "#!/bin/sh\necho \"args: $*\"\nif [ ! -f \"" + updated + "\" ]; then echo 'Unable to locate package'; exit 100; fi\n" +
		"printf '#!/bin/sh\\necho git version 9.9\\n' > \"" + git + "\"\nchmod +x \"" + git + "\"\n"
	os.WriteFile(filepath.Join(bin, "pkg"), []byte(pkg), 0o755)
	os.WriteFile(filepath.Join(bin, "apt-get"), []byte("#!/bin/sh\necho \"apt-get $*\"\n: > \""+updated+"\"\n"), 0o755)
	g.env = []string{"PREFIX=" + prefix, "HOME=" + t.TempDir(), "PATH=" + bin + ":/usr/bin:/bin"}
	r, logs := ask(map[string]any{"op": "install", "ssh": true})
	if r["ok"] != true {
		t.Fatalf("install: %v (log %q)", r, logs)
	}
	for _, want := range []string{"Unable to locate package", "apt-get update", "trying again", "git openssh"} {
		if !strings.Contains(logs, want) {
			t.Fatalf("log lacks %q: %q", want, logs)
		}
	}
}

func TestGitInstallThatKeepsFailingSaysSo(t *testing.T) {
	ask, g := gitClient(t)
	prefix := t.TempDir()
	bin := filepath.Join(prefix, "bin")
	os.MkdirAll(bin, 0o755)
	os.WriteFile(filepath.Join(bin, "pkg"), []byte("#!/bin/sh\necho \"args: $*\"\nexit 100\n"), 0o755)
	g.env = []string{"PREFIX=" + prefix, "HOME=" + t.TempDir(), "PATH=" + bin + ":/usr/bin:/bin"}
	r, logs := ask(map[string]any{"op": "install"})
	if r["ok"] != false || r["code"] != "failed" {
		t.Fatalf("install: %v (log %q)", r, logs)
	}
	// Without apt-get the lists are updated through pkg.
	if !strings.Contains(logs, "args: update -y") || strings.Contains(logs, "openssh") {
		t.Fatalf("log: %q", logs)
	}
}

func TestGitStreamsWhatGitPrintsOnItsErrorOutput(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	dir := t.TempDir()
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"init", "-b", "main"}})
	r, logs := ask(map[string]any{"op": "run", "cwd": dir, "stream": true, "args": []string{"checkout", "nowhere"}})
	if r["exit"] == float64(0) || !strings.Contains(logs, "nowhere") || !strings.Contains(r["err"].(string), "nowhere") {
		t.Fatalf("exit=%v logs=%q err=%q", r["exit"], logs, r["err"])
	}
	_, quiet := ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"checkout", "nowhere"}})
	if quiet != "" {
		t.Fatalf("a request that did not ask for it got log messages: %q", quiet)
	}
}

func TestGitAskpassAnswersForTheUserNameAndThePassword(t *testing.T) {
	t.Setenv("WCGIT_USER", "octo")
	t.Setenv("WCGIT_PASS", "s3cret")
	var b strings.Builder
	Askpass(&b, []string{"Username for 'https://github.com': "})
	Askpass(&b, []string{"Password for 'https://octo@github.com': "})
	if b.String() != "octo\ns3cret\n" {
		t.Fatalf("got %q", b.String())
	}
}

func TestGitHandsCredentialsToGitThroughTheEnvironment(t *testing.T) {
	needGit(t)
	ask, g := gitClient(t)
	// The stand-in "git" prints the variables it was started with, so the test sees what git would get.
	prefix := t.TempDir()
	os.MkdirAll(filepath.Join(prefix, "bin"), 0o755)
	fake := "#!/bin/sh\necho \"user=$WCGIT_USER pass=$WCGIT_PASS askpass=$WCGIT_ASKPASS\"\necho \"helper=$GIT_ASKPASS\"\n"
	os.WriteFile(filepath.Join(prefix, "bin", "git"), []byte(fake), 0o755)
	g.env = []string{"PREFIX=" + prefix, "HOME=" + t.TempDir(), "PATH=" + filepath.Join(prefix, "bin") + ":/usr/bin:/bin"}
	r, _ := ask(map[string]any{"op": "run", "cwd": t.TempDir(), "user": "octo", "pass": "s3cret", "args": []string{"fetch"}})
	out, _ := r["out"].(string)
	if !strings.Contains(out, "user=octo pass=s3cret askpass=1") || !strings.Contains(out, "helper=/") {
		t.Fatalf("out=%q reply=%v", out, r)
	}
	r, _ = ask(map[string]any{"op": "run", "cwd": t.TempDir(), "args": []string{"fetch"}})
	if out, _ := r["out"].(string); strings.Contains(out, "s3cret") || !strings.Contains(out, "askpass=\n") {
		t.Fatalf("a request without credentials must not carry any: %q", out)
	}
}

func TestGitStateSeesAMergeInProgress(t *testing.T) {
	needGit(t)
	ask, _ := gitClient(t)
	dir := t.TempDir()
	run := func(args ...string) {
		t.Helper()
		if r, _ := ask(map[string]any{"op": "run", "cwd": dir, "args": args}); r["ok"] != true {
			t.Fatalf("%v: %v", args, r)
		}
	}
	write := func(text string) { os.WriteFile(filepath.Join(dir, "a.txt"), []byte(text), 0o644) }
	run("init", "-b", "main")
	run("config", "user.name", "T")
	run("config", "user.email", "t@example.com")
	write("one\n")
	run("add", "a.txt")
	run("commit", "-m", "first")
	run("checkout", "-b", "side")
	write("side\n")
	run("commit", "-am", "side")
	run("checkout", "main")
	write("main\n")
	run("commit", "-am", "main")
	r, _ := ask(map[string]any{"op": "state", "cwd": dir})
	if r["ok"] != true || r["repo"] != true || r["merging"] != false {
		t.Fatalf("clean: %v", r)
	}
	ask(map[string]any{"op": "run", "cwd": dir, "args": []string{"merge", "side"}}) // conflicts: exits with 1
	r, _ = ask(map[string]any{"op": "state", "cwd": dir})
	if r["merging"] != true || r["rebasing"] != false {
		t.Fatalf("merging: %v", r)
	}
	r, _ = ask(map[string]any{"op": "state", "cwd": t.TempDir()})
	if r["ok"] != true || r["repo"] != false {
		t.Fatalf("outside a repository: %v", r)
	}
}

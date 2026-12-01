package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
)

// The git view: runs git for the app over a WebSocket of its own (/git). The app sends one JSON request per message,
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

const (
	defaultGitTimeout = 120
	maxGitTimeout     = 3600
	defaultGitOutput  = 4 << 20
	maxGitOutput      = 16 << 20
)

// allowedGit is every git subcommand the app may run. Anything else is refused.
var allowedGit = map[string]bool{
	"add": true, "apply": true, "blame": true, "branch": true, "cat-file": true, "checkout": true,
	"cherry-pick": true, "clean": true, "clone": true, "commit": true, "config": true, "credential": true,
	"describe": true, "diff": true, "fetch": true, "for-each-ref": true, "grep": true, "init": true,
	"log": true, "ls-files": true, "ls-remote": true, "ls-tree": true, "merge": true, "mv": true,
	"pull": true, "push": true, "rebase": true, "remote": true, "reset": true, "restore": true,
	"rev-list": true, "rev-parse": true, "revert": true, "rm": true, "shortlog": true, "show": true,
	"show-ref": true, "stash": true, "status": true, "switch": true, "symbolic-ref": true, "tag": true,
	"update-index": true, "worktree": true,
}

// readOnlyGit are the subcommands that only look: they run without taking git's optional locks, so a look never
// makes a write that is going on in a terminal fail.
var readOnlyGit = map[string]bool{
	"status": true, "diff": true, "log": true, "show": true, "blame": true, "rev-parse": true, "ls-files": true,
	"for-each-ref": true, "rev-list": true, "describe": true, "cat-file": true, "ls-tree": true, "show-ref": true,
}

type gitRequest struct {
	ID      int64    `json:"id"`
	Op      string   `json:"op"`
	Cwd     string   `json:"cwd"`
	Args    []string `json:"args"`
	Stdin   string   `json:"stdin"`
	Timeout int      `json:"timeout"`
	Max     int      `json:"maxBytes"`
	// Stream sends what git prints on its error output (its progress) as log messages while it runs.
	Stream bool `json:"stream"`
	// User and Pass answer git's questions for a name and a password or token; they are handed to git through
	// the environment (see askpass), never on its command line.
	User string `json:"user"`
	Pass string `json:"pass"`
	// SSH makes "install" add OpenSSH, which remotes with ssh addresses need.
	SSH bool `json:"ssh"`
}

// askpass is what git runs, as this same program with WCGIT_ASKPASS=1, when it needs a user name or a password.
func askpass(w io.Writer, args []string) {
	prompt := strings.ToLower(strings.Join(args, " "))
	if strings.Contains(prompt, "username") {
		io.WriteString(w, os.Getenv("WCGIT_USER")+"\n")
		return
	}
	io.WriteString(w, os.Getenv("WCGIT_PASS")+"\n")
}

// tee passes what is written on to a function as text, and to a buffer.
type teeLog struct {
	buf *limitBuffer
	fn  func(string)
}

func (t *teeLog) Write(p []byte) (int, error) {
	if t.fn != nil && len(p) > 0 {
		t.fn(string(p))
	}
	return t.buf.Write(p)
}

// gitEnv is the environment git runs in: the server's own, with git told never to ask or page, to speak plainly,
// and to trust folders on shared storage (whose owner Android does not report the way git wants).
func gitEnv(base []string, cwd string) []string {
	env := buildEnv(base)
	env = append(env,
		"GIT_TERMINAL_PROMPT=0",
		"GIT_PAGER=cat",
		"GIT_EDITOR=true",
		"GIT_MERGE_AUTOEDIT=no",
		"GIT_SSH_COMMAND=ssh -o BatchMode=yes -o StrictHostKeyChecking=accept-new",
		"LC_ALL=C.UTF-8",
	)
	conf := [][2]string{
		{"safe.directory", "*"},
		{"core.quotepath", "false"},
		{"color.ui", "false"},
	}
	// Shared storage cannot keep file modes, so a repository copied there would show every file as changed.
	if strings.HasPrefix(cwd, "/storage/") || strings.HasPrefix(cwd, "/sdcard") {
		conf = append(conf, [2]string{"core.fileMode", "false"})
	}
	env = append(env, "GIT_CONFIG_COUNT="+strconv.Itoa(len(conf)))
	for i, kv := range conf {
		env = append(env, "GIT_CONFIG_KEY_"+strconv.Itoa(i)+"="+kv[0], "GIT_CONFIG_VALUE_"+strconv.Itoa(i)+"="+kv[1])
	}
	return env
}

// findGit is the git program, from Termux's PATH, or "" when it is not installed.
func findGit(env []string) string {
	prefix := envValue(env, "PREFIX")
	for _, p := range []string{prefix + "/bin/git", "/usr/bin/git", "/bin/git"} {
		if isExecutableFile(p) {
			return p
		}
	}
	for _, dir := range filepath.SplitList(envValue(env, "PATH")) {
		if p := filepath.Join(dir, "git"); isExecutableFile(p) {
			return p
		}
	}
	return ""
}

// limitBuffer keeps the first max bytes and notes that more came.
type limitBuffer struct {
	buf       bytes.Buffer
	max       int
	truncated bool
}

func (l *limitBuffer) Write(p []byte) (int, error) {
	room := l.max - l.buf.Len()
	if room <= 0 {
		l.truncated = true
		return len(p), nil
	}
	if len(p) > room {
		l.buf.Write(p[:room])
		l.truncated = true
		return len(p), nil
	}
	return l.buf.Write(p)
}

// startGroup runs cmd in a process group of its own, which is killed as a whole when ctx ends: git starts helpers
// (ssh, credential programs) that would otherwise outlive it.
func startGroup(ctx context.Context, cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	cmd.Cancel = func() error {
		if cmd.Process == nil {
			return nil
		}
		return syscall.Kill(-cmd.Process.Pid, syscall.SIGKILL)
	}
	cmd.WaitDelay = 2 * time.Second
}

func (s *Server) runGit(ctx context.Context, req gitRequest, onLog func(string)) ([]byte, *fsFailure) {
	if len(req.Args) == 0 || strings.HasPrefix(req.Args[0], "-") || !allowedGit[req.Args[0]] {
		return nil, &fsFailure{"bad", "That git command is not allowed"}
	}
	for _, a := range req.Args {
		if strings.ContainsRune(a, 0) {
			return nil, &fsFailure{"bad", "An argument cannot hold a NUL character"}
		}
	}
	cwd, bad := s.fs.resolve(req.Cwd)
	if bad != nil {
		return nil, bad
	}
	if st, err := os.Stat(cwd); err != nil || !st.IsDir() {
		// Clone and init may create the folder themselves, but a folder that is missing for a normal command is a
		// problem the app can explain (Termux has no access to the storage, or the folder was deleted).
		if err != nil && errors.Is(err, os.ErrPermission) {
			return nil, &fsFailure{"denied", "Termux is not allowed to open this folder"}
		}
		return nil, &fsFailure{"nocwd", "This folder is not there, or Termux cannot see it"}
	}
	env := gitEnv(s.mgr.baseEnv, cwd)
	git := findGit(env)
	if git == "" {
		return nil, &fsFailure{"nogit", "Git is not installed in Termux"}
	}
	timeout := req.Timeout
	if timeout <= 0 {
		timeout = defaultGitTimeout
	}
	if timeout > maxGitTimeout {
		timeout = maxGitTimeout
	}
	limit := req.Max
	if limit <= 0 {
		limit = defaultGitOutput
	}
	if limit > maxGitOutput {
		limit = maxGitOutput
	}
	ctx, cancel := context.WithTimeout(ctx, time.Duration(timeout)*time.Second)
	defer cancel()
	if readOnlyGit[req.Args[0]] {
		env = append(env, "GIT_OPTIONAL_LOCKS=0")
	}
	if req.User != "" || req.Pass != "" {
		if self, err := os.Executable(); err == nil {
			env = append(env, "GIT_ASKPASS="+self, "WCGIT_ASKPASS=1", "WCGIT_USER="+req.User, "WCGIT_PASS="+req.Pass)
		}
	}
	cmd := exec.CommandContext(ctx, git, req.Args...)
	startGroup(ctx, cmd)
	cmd.Dir = cwd
	cmd.Env = env
	if req.Stdin != "" {
		cmd.Stdin = strings.NewReader(req.Stdin)
	}
	out := &limitBuffer{max: limit}
	errOut := &limitBuffer{max: 256 << 10}
	cmd.Stdout = out
	if req.Stream && onLog != nil {
		cmd.Stderr = &teeLog{buf: errOut, fn: onLog}
	} else {
		cmd.Stderr = errOut
	}
	started := time.Now()
	runErr := cmd.Start()
	if runErr == nil {
		untrack := s.jobs.track("git "+req.Args[0], cwd, cmd)
		runErr = cmd.Wait()
		untrack()
	}
	exit := 0
	if runErr != nil {
		var ee *exec.ExitError
		switch {
		case errors.As(runErr, &ee):
			exit = ee.ExitCode()
			if exit < 0 {
				exit = 137
			}
		case ctx.Err() != nil:
			exit = 124
		default:
			return nil, &fsFailure{"failed", runErr.Error()}
		}
	}
	timedOut := errors.Is(ctx.Err(), context.DeadlineExceeded)
	reply := map[string]any{
		"exit": exit, "out": out.buf.String(), "err": errOut.buf.String(),
		"truncated": out.truncated, "timedOut": timedOut, "ms": time.Since(started).Milliseconds(),
	}
	return mustJSON(reply), nil
}

func mustJSON(v any) []byte {
	b, _ := json.Marshal(v)
	return b
}

func (s *Server) probeGit() map[string]any {
	env := gitEnv(s.mgr.baseEnv, "")
	git := findGit(env)
	if git == "" {
		return map[string]any{"installed": false, "pkg": findPkg(env) != ""}
	}
	out, err := exec.Command(git, "--version").Output()
	version := strings.TrimSpace(string(out))
	if err != nil {
		version = ""
	}
	return map[string]any{"installed": true, "version": version, "path": git, "pkg": findPkg(env) != ""}
}

func findPkg(env []string) string {
	p := envValue(env, "PREFIX") + "/bin/pkg"
	if isExecutableFile(p) {
		return p
	}
	return ""
}

// installGit runs `pkg install -y git` (with openssh too when ssh is asked for), sending what it prints as log
// messages. If that fails it updates the package lists and tries once more.
func (s *Server) installGit(ctx context.Context, id int64, ssh bool, send func([]byte) error) *fsFailure {
	env := gitEnv(s.mgr.baseEnv, "")
	pkg := findPkg(env)
	if pkg == "" {
		return &fsFailure{"nopkg", "Termux's package manager (pkg) was not found"}
	}
	env = append(env, "DEBIAN_FRONTEND=noninteractive")
	ctx, cancel := context.WithTimeout(ctx, 20*time.Minute)
	defer cancel()
	log := func(text string) {
		_ = send(mustJSON(map[string]any{"id": id, "type": "log", "text": text}))
	}
	install := []string{pkg, "install", "-y", "-o", "Dpkg::Options::=--force-confold", "git"}
	if ssh {
		install = append(install, "openssh")
	}
	runErr := runLogged(ctx, env, install, log)
	if runErr != nil && ctx.Err() == nil {
		log("\nThat did not work. Updating the package lists and trying again.\n")
		update := []string{pkg, "update", "-y"}
		if apt := envValue(env, "PREFIX") + "/bin/apt-get"; isExecutableFile(apt) {
			update = []string{apt, "update"}
		}
		// A mirror that fails can make the update end badly although the lists that matter arrived.
		_ = runLogged(ctx, env, update, log)
		runErr = runLogged(ctx, env, install, log)
	}
	if runErr != nil {
		var ee *exec.ExitError
		if errors.As(runErr, &ee) {
			return &fsFailure{"failed", "pkg ended with code " + strconv.Itoa(ee.ExitCode())}
		}
		return failure(runErr)
	}
	if findGit(env) == "" {
		return &fsFailure{"nogit", "Git is still not found after installing"}
	}
	return nil
}

// runLogged runs a command to its end, handing what it prints (both outputs, as it comes) to log.
func runLogged(ctx context.Context, env, argv []string, log func(string)) error {
	cmd := exec.CommandContext(ctx, argv[0], argv[1:]...)
	startGroup(ctx, cmd)
	cmd.Env = env
	pr, pw, err := os.Pipe()
	if err != nil {
		return err
	}
	cmd.Stdout = pw
	cmd.Stderr = pw
	if err := cmd.Start(); err != nil {
		pr.Close()
		pw.Close()
		return err
	}
	pw.Close()
	done := make(chan struct{})
	go func() {
		defer close(done)
		buf := make([]byte, 4096)
		for {
			n, err := pr.Read(buf)
			if n > 0 {
				log(string(buf[:n]))
			}
			if err != nil {
				return
			}
		}
	}()
	runErr := cmd.Wait()
	<-done
	pr.Close()
	return runErr
}

func (s *Server) handleGit(w http.ResponseWriter, r *http.Request) {
	conn, err := upgrade(w, r)
	if err != nil {
		return
	}
	s.mgr.fsOpen.Add(1)
	ctx, cancel := context.WithCancel(context.Background())
	var wg sync.WaitGroup
	defer func() {
		cancel()
		wg.Wait()
		s.mgr.fsOpen.Add(-1)
		conn.close()
	}()
	send := func(b []byte) error { return conn.write(opText, b) }
	for {
		op, data, err := conn.readMessage()
		if err != nil {
			return
		}
		if op != opText {
			continue
		}
		s.mgr.touch()
		var c control
		if json.Unmarshal(data, &c) == nil && strings.EqualFold(c.Type, "ping") {
			_ = conn.writeText(`{"type":"pong"}`)
			continue
		}
		var req gitRequest
		if err := json.Unmarshal(data, &req); err != nil {
			_ = send(encodeReply(0, nil, &fsFailure{"bad", "Not a request"}))
			continue
		}
		wg.Add(1)
		go func() {
			defer wg.Done()
			switch strings.ToLower(req.Op) {
			case "probe":
				_ = send(encodeReply(req.ID, s.probeGit(), nil))
			case "install":
				bad := s.installGit(ctx, req.ID, req.SSH, send)
				_ = send(encodeReply(req.ID, nil, bad))
			case "state":
				out, bad := s.gitState(ctx, req)
				_ = send(encodeReply(req.ID, out, bad))
			case "run":
				raw, bad := s.runGit(ctx, req, func(text string) {
					_ = send(mustJSON(map[string]any{"id": req.ID, "type": "log", "text": text}))
				})
				if bad != nil {
					_ = send(encodeReply(req.ID, nil, bad))
					return
				}
				var m map[string]any
				_ = json.Unmarshal(raw, &m)
				_ = send(encodeReply(req.ID, m, nil))
			default:
				_ = send(encodeReply(req.ID, nil, &fsFailure{"bad", "Unknown request"}))
			}
		}()
	}
}

// gitState says which long operation a repository is in the middle of, from the marker files git leaves in its folder:
// a merge, a cherry-pick, a revert, a rebase or a bisect.
func (s *Server) gitState(ctx context.Context, req gitRequest) (map[string]any, *fsFailure) {
	req.Args = []string{"rev-parse", "--absolute-git-dir"}
	raw, bad := s.runGit(ctx, req, nil)
	if bad != nil {
		return nil, bad
	}
	var m map[string]any
	_ = json.Unmarshal(raw, &m)
	if exit, _ := m["exit"].(float64); exit != 0 {
		return map[string]any{"repo": false}, nil
	}
	dir := strings.TrimSpace(m["out"].(string))
	has := func(name string) bool {
		_, err := os.Stat(filepath.Join(dir, name))
		return err == nil
	}
	return map[string]any{
		"repo": true, "gitDir": dir,
		"merging": has("MERGE_HEAD"), "cherryPicking": has("CHERRY_PICK_HEAD"), "reverting": has("REVERT_HEAD"),
		"rebasing": has("rebase-merge") || has("rebase-apply"), "bisecting": has("BISECT_LOG"),
	}, nil
}

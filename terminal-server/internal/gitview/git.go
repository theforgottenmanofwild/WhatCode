// Package gitview runs git for the app: the commands it may run, the environment git runs in, a probe for git and
// an install of it through Termux's package manager, and the WebSocket that carries the requests.
package gitview

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"

	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wire"
)

// Live is what the git view needs from the server: to say that it is in use, and to keep the server from exiting
// while a view is open.
type Live interface {
	Touch()
	Hold() (release func())
}

// Git is the git view of the server.
type Git struct {
	env     []string
	resolve func(path string) (string, *wire.Failure)
	track   func(name, belongsTo string, cmd *exec.Cmd) func()
	live    Live
}

// New makes the git view. Git runs in env (Termux's, see shell.BuildEnv); resolve turns the folder a request names
// into a full path; track lists a running command with the other processes of the server and returns the function
// that ends its entry; live is the server's.
func New(env []string, resolve func(path string) (string, *wire.Failure), track func(name, belongsTo string, cmd *exec.Cmd) func(), live Live) *Git {
	return &Git{env: env, resolve: resolve, track: track, live: live}
}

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
	env := shell.BuildEnv(base)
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
	prefix := shell.EnvValue(env, "PREFIX")
	for _, p := range []string{prefix + "/bin/git", "/usr/bin/git", "/bin/git"} {
		if shell.IsExecutableFile(p) {
			return p
		}
	}
	for _, dir := range filepath.SplitList(shell.EnvValue(env, "PATH")) {
		if p := filepath.Join(dir, "git"); shell.IsExecutableFile(p) {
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

func (g *Git) runGit(ctx context.Context, req gitRequest, onLog func(string)) ([]byte, *wire.Failure) {
	if len(req.Args) == 0 || strings.HasPrefix(req.Args[0], "-") || !allowedGit[req.Args[0]] {
		return nil, wire.Fail("bad", "That git command is not allowed")
	}
	for _, a := range req.Args {
		if strings.ContainsRune(a, 0) {
			return nil, wire.Fail("bad", "An argument cannot hold a NUL character")
		}
	}
	cwd, bad := g.resolve(req.Cwd)
	if bad != nil {
		return nil, bad
	}
	if st, err := os.Stat(cwd); err != nil || !st.IsDir() {
		// Clone and init may create the folder themselves, but a folder that is missing for a normal command is a
		// problem the app can explain (Termux has no access to the storage, or the folder was deleted).
		if err != nil && errors.Is(err, os.ErrPermission) {
			return nil, wire.Fail("denied", "Termux is not allowed to open this folder")
		}
		return nil, wire.Fail("nocwd", "This folder is not there, or Termux cannot see it")
	}
	env := gitEnv(g.env, cwd)
	git := findGit(env)
	if git == "" {
		return nil, wire.Fail("nogit", "Git is not installed in Termux")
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
		untrack := g.track("git "+req.Args[0], cwd, cmd)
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
			return nil, wire.Fail("failed", runErr.Error())
		}
	}
	timedOut := errors.Is(ctx.Err(), context.DeadlineExceeded)
	reply := map[string]any{
		"exit": exit, "out": out.buf.String(), "err": errOut.buf.String(),
		"truncated": out.truncated, "timedOut": timedOut, "ms": time.Since(started).Milliseconds(),
	}
	return wire.MustJSON(reply), nil
}

func (g *Git) probeGit() map[string]any {
	env := gitEnv(g.env, "")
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

// gitState says which long operation a repository is in the middle of, from the marker files git leaves in its folder:
// a merge, a cherry-pick, a revert, a rebase or a bisect.
func (g *Git) gitState(ctx context.Context, req gitRequest) (map[string]any, *wire.Failure) {
	req.Args = []string{"rev-parse", "--absolute-git-dir"}
	raw, bad := g.runGit(ctx, req, nil)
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

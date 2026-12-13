package jobs

import (
	"errors"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wire"
)

// Package jobs runs the programs the app asks the server to run without a terminal, and lists everything the server
// runs. Jobs are programs the app asks this server to run without a terminal: a language server with plain pipes for its
// input and output (the stream goes to the app over a WebSocket), or an install that only writes a log. The command,
// its environment and its folder are given whole by the app, which knows what environment (Termux or the built-in
// Linux) the program belongs in; nothing is inherited from this server. Every job runs in a process group of its own
// that is ended as a whole, and every job ends when the app lets go of it (its connection drops, or it has not been
// heard from for the job's lease).

const pumpBufferSize = 32 * 1024

const (
	maxJobs      = 32
	jobLogCap    = 4 << 20
	finishedKeep = 10 * time.Minute
	stopGrace    = 3 * time.Second
	maxArgs      = 256
	maxEnvBytes  = 64 << 10
)

var jobKinds = map[string]bool{"lsp": true, "install": true, "other": true}

type Spec struct {
	ID        string            `json:"id"`
	Kind      string            `json:"kind"`
	Name      string            `json:"name"`
	BelongsTo string            `json:"belongsTo"`
	Argv      []string          `json:"argv"`
	Env       map[string]string `json:"env"`
	Cwd       string            `json:"cwd"`
	// Lease is the number of seconds after which the job is ended when the app has not been heard from (0: no lease).
	Lease int `json:"leaseSeconds"`
}

func (sp *Spec) validate() error {
	if !wire.ValidID(sp.ID) {
		return errors.New("bad job id")
	}
	if !jobKinds[sp.Kind] {
		return errors.New("bad job kind")
	}
	if len(sp.Argv) == 0 || len(sp.Argv) > maxArgs {
		return errors.New("bad command")
	}
	if !strings.HasPrefix(sp.Argv[0], "/") || !shell.IsExecutableFile(sp.Argv[0]) {
		return errors.New("the program is not an executable file with a full path")
	}
	for _, a := range sp.Argv {
		if strings.ContainsRune(a, 0) {
			return errors.New("an argument cannot hold a NUL character")
		}
	}
	size := 0
	for k, v := range sp.Env {
		if k == "" || strings.ContainsAny(k, "=\x00") || strings.ContainsRune(v, 0) {
			return errors.New("bad environment")
		}
		size += len(k) + len(v) + 2
	}
	if size > maxEnvBytes {
		return errors.New("the environment is too big")
	}
	if sp.Cwd != "" {
		if !strings.HasPrefix(sp.Cwd, "/") {
			return errors.New("the folder needs a full path")
		}
		if st, err := os.Stat(sp.Cwd); err != nil || !st.IsDir() {
			return errors.New("the folder is not there")
		}
	}
	if sp.Lease < 0 || sp.Lease > 86400 {
		return errors.New("bad lease")
	}
	return nil
}

// cappedFile is a log that stops growing at jobLogCap.
type cappedFile struct {
	mu     sync.Mutex
	f      *os.File
	n      int64
	closed bool
}

func (c *cappedFile) Write(p []byte) (int, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.closed || c.n >= jobLogCap {
		return len(p), nil
	}
	room := jobLogCap - c.n
	chunk := p
	full := false
	if int64(len(p)) > room {
		chunk = p[:room]
		full = true
	}
	n, err := c.f.Write(chunk)
	c.n += int64(n)
	if err == nil && full {
		c.f.WriteString("\n[the log is full; the rest is not kept]\n")
		c.n = jobLogCap
	}
	return len(p), nil
}

func (c *cappedFile) close() {
	c.mu.Lock()
	if !c.closed {
		c.closed = true
		c.f.Close()
	}
	c.mu.Unlock()
}

type job struct {
	spec       Spec
	mode       string // "stdio", "headless" or "tracked"
	cmd        *exec.Cmd
	pid        int
	startTicks uint64
	started    time.Time
	logPath    string
	log        *cappedFile
	stdin      io.WriteCloser
	stdout     io.ReadCloser
	stdinMu    sync.Mutex
	release    func() // lets the server exit again; nil for a tracked process

	mu     sync.Mutex
	exited bool
	code   int
	ended  time.Time
}

func (j *job) writeStdin(p []byte) {
	j.stdinMu.Lock()
	defer j.stdinMu.Unlock()
	if j.stdin != nil {
		_, _ = j.stdin.Write(p)
	}
}

// Table is the jobs of the server and the way to list and stop everything it runs.
type Table struct {
	mgr     *shell.Manager
	logDir  string
	started time.Time // when the server started
	now     func() time.Time

	mu   sync.Mutex
	jobs map[string]*job
	seq  int64
	// appSeen is when the app last made a request (unix nanoseconds).
	appSeen atomic.Int64
}

// NewTable makes the table of jobs. Its jobs keep mgr's server alive while they run, its logs go to logDir, and
// started is when the server started, for the list of processes.
func NewTable(mgr *shell.Manager, logDir string, started time.Time) *Table {
	t := &Table{mgr: mgr, logDir: logDir, started: started, now: time.Now, jobs: map[string]*job{}}
	t.Touch()
	return t
}

// SetLogDir says where the logs of jobs go from now on.
func (t *Table) SetLogDir(dir string) {
	t.mu.Lock()
	t.logDir = dir
	t.mu.Unlock()
}

// Touch records that the app made a request, which keeps the jobs with a lease alive.
func (t *Table) Touch() { t.appSeen.Store(t.now().UnixNano()) }

func envList(m map[string]string) []string {
	out := make([]string, 0, len(m))
	for k, v := range m {
		out = append(out, k+"="+v)
	}
	sort.Strings(out)
	return out
}

func (t *Table) running() int {
	n := 0
	for _, j := range t.jobs {
		if !j.exited && j.mode != "tracked" {
			n++
		}
	}
	return n
}

// Start runs a job. With stdio the program's input and output are kept for the caller; without, both outputs go to the log.
func (t *Table) Start(spec Spec, stdio bool) (*job, error) {
	if err := spec.validate(); err != nil {
		return nil, err
	}
	t.mu.Lock()
	defer t.mu.Unlock()
	if old := t.jobs[spec.ID]; old != nil {
		old.mu.Lock()
		exited := old.exited
		old.mu.Unlock()
		if !exited {
			return nil, errDuplicate
		}
		delete(t.jobs, spec.ID)
	}
	if t.running() >= maxJobs {
		return nil, errTooMany
	}
	if err := os.MkdirAll(t.logDir, 0o700); err != nil {
		return nil, err
	}
	logPath := filepath.Join(t.logDir, spec.ID+".log")
	lf, err := os.OpenFile(logPath, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return nil, err
	}
	log := &cappedFile{f: lf}
	cmd := exec.Command(spec.Argv[0], spec.Argv[1:]...)
	cmd.Env = envList(spec.Env)
	cmd.Dir = spec.Cwd
	if cmd.Dir == "" {
		cmd.Dir = os.TempDir()
	}
	cmd.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	cmd.WaitDelay = 2 * time.Second
	cmd.Stderr = log
	j := &job{spec: spec, mode: "headless", cmd: cmd, started: t.now(), logPath: logPath, log: log}
	if stdio {
		j.mode = "stdio"
		if j.stdin, err = cmd.StdinPipe(); err == nil {
			j.stdout, err = cmd.StdoutPipe()
		}
		if err != nil {
			log.close()
			return nil, err
		}
	} else {
		cmd.Stdout = log
	}
	if err := cmd.Start(); err != nil {
		log.close()
		return nil, err
	}
	j.pid = cmd.Process.Pid
	j.startTicks = shell.StartTicks(j.pid)
	t.jobs[spec.ID] = j
	j.release = t.mgr.Hold()
	if !stdio {
		go func() { t.finish(j, shell.ExitCode(cmd)) }()
	}
	return j, nil
}

var (
	errDuplicate = errors.New("a job with this id is already running")
	errTooMany   = errors.New("too many jobs are running")
)

// finish records the end of a job.
func (t *Table) finish(j *job, code int) {
	j.mu.Lock()
	if j.exited {
		j.mu.Unlock()
		return
	}
	j.exited = true
	j.code = code
	j.ended = t.now()
	j.mu.Unlock()
	if j.log != nil {
		j.log.close()
	}
	if j.release != nil {
		j.release()
	}
}

// Track lists a process another part of the server started (a git command), so that it shows on the Processes page
// and can be stopped. The returned function ends the entry.
func (t *Table) Track(name, belongsTo string, cmd *exec.Cmd) func() {
	if cmd.Process == nil {
		return func() {}
	}
	t.mu.Lock()
	t.seq++
	id := "git-" + strconv.FormatInt(t.seq, 10)
	j := &job{spec: Spec{ID: id, Kind: "other", Name: name, BelongsTo: belongsTo}, mode: "tracked", cmd: cmd,
		pid: cmd.Process.Pid, startTicks: shell.StartTicks(cmd.Process.Pid), started: t.now()}
	t.jobs[id] = j
	t.mu.Unlock()
	return func() { t.finish(j, 0) }
}

// Stop ends a job: with force at once, otherwise it is asked to end and killed when it has not after stopGrace.
// It returns false when there is no running job with this id (a job that has ended is never signalled).
func (t *Table) Stop(id string, force bool) bool {
	t.mu.Lock()
	j := t.jobs[id]
	t.mu.Unlock()
	if j == nil {
		return false
	}
	j.mu.Lock()
	if j.exited {
		j.mu.Unlock()
		return false
	}
	if force {
		shell.KillGroup(j.cmd, syscall.SIGKILL)
	} else {
		shell.KillGroup(j.cmd, syscall.SIGTERM)
	}
	j.mu.Unlock()
	if !force {
		go func() {
			time.Sleep(stopGrace)
			j.mu.Lock()
			if !j.exited {
				shell.KillGroup(j.cmd, syscall.SIGKILL)
			}
			j.mu.Unlock()
		}()
	}
	return true
}

// Reap ends jobs whose lease ran out and forgets the ones that ended long ago.
func (t *Table) Reap() {
	now := t.now()
	silent := now.Sub(time.Unix(0, t.appSeen.Load()))
	t.mu.Lock()
	var expire []string
	for id, j := range t.jobs {
		j.mu.Lock()
		exited, ended := j.exited, j.ended
		j.mu.Unlock()
		switch {
		case exited && now.Sub(ended) > finishedKeep:
			delete(t.jobs, id)
			if j.logPath != "" {
				os.Remove(j.logPath)
			}
		case !exited && j.spec.Lease > 0 && silent > time.Duration(j.spec.Lease)*time.Second:
			expire = append(expire, id)
		}
	}
	t.mu.Unlock()
	for _, id := range expire {
		t.Stop(id, false)
	}
}

package main

import (
	"errors"
	"fmt"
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
)

// Jobs are programs the app asks this server to run without a terminal: a language server with plain pipes for its
// input and output (the stream goes to the app over a WebSocket), or an install that only writes a log. The command,
// its environment and its folder are given whole by the app, which knows what environment (Termux or the built-in
// Linux) the program belongs in; nothing is inherited from this server. Every job runs in a process group of its own
// that is ended as a whole, and every job ends when the app lets go of it (its connection drops, or it has not been
// heard from for the job's lease).

const (
	maxJobs      = 32
	jobLogCap    = 4 << 20
	finishedKeep = 10 * time.Minute
	stopGrace    = 3 * time.Second
	maxArgs      = 256
	maxEnvBytes  = 64 << 10
)

var jobKinds = map[string]bool{"lsp": true, "install": true, "other": true}

type jobSpec struct {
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

func (sp *jobSpec) validate() error {
	if !sessionID.MatchString(sp.ID) {
		return errors.New("bad job id")
	}
	if !jobKinds[sp.Kind] {
		return errors.New("bad job kind")
	}
	if len(sp.Argv) == 0 || len(sp.Argv) > maxArgs {
		return errors.New("bad command")
	}
	if !strings.HasPrefix(sp.Argv[0], "/") || !isExecutableFile(sp.Argv[0]) {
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
	spec       jobSpec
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

type jobTable struct {
	mgr    *Manager
	logDir string
	now    func() time.Time

	mu   sync.Mutex
	jobs map[string]*job
	seq  int64
	// appSeen is when the app last made a request (unix nanoseconds).
	appSeen atomic.Int64
}

func newJobTable(mgr *Manager, logDir string) *jobTable {
	t := &jobTable{mgr: mgr, logDir: logDir, now: time.Now, jobs: map[string]*job{}}
	t.touch()
	return t
}

func (t *jobTable) touch() { t.appSeen.Store(t.now().UnixNano()) }

// procStartTicks is the moment a process started, in clock ticks since boot (field 22 of /proc/<pid>/stat), which
// tells it apart from another process that later gets the same number.
func procStartTicks(pid int) uint64 {
	b, err := os.ReadFile("/proc/" + strconv.Itoa(pid) + "/stat")
	if err != nil {
		return 0
	}
	s := string(b)
	i := strings.LastIndexByte(s, ')')
	if i < 0 {
		return 0
	}
	f := strings.Fields(s[i+1:])
	if len(f) < 20 {
		return 0
	}
	n, _ := strconv.ParseUint(f[19], 10, 64)
	return n
}

// procRssKb is the resident memory of a process in kB, or 0 when it cannot be read.
func procRssKb(pid int) int64 {
	b, err := os.ReadFile("/proc/" + strconv.Itoa(pid) + "/status")
	if err != nil {
		return 0
	}
	for _, line := range strings.Split(string(b), "\n") {
		if strings.HasPrefix(line, "VmRSS:") {
			f := strings.Fields(strings.TrimPrefix(line, "VmRSS:"))
			if len(f) > 0 {
				n, _ := strconv.ParseInt(f[0], 10, 64)
				return n
			}
		}
	}
	return 0
}

func envList(m map[string]string) []string {
	out := make([]string, 0, len(m))
	for k, v := range m {
		out = append(out, k+"="+v)
	}
	sort.Strings(out)
	return out
}

func (t *jobTable) running() int {
	n := 0
	for _, j := range t.jobs {
		if !j.exited && j.mode != "tracked" {
			n++
		}
	}
	return n
}

// start runs a job. With stdio the program's input and output are kept for the caller; without, both outputs go to the log.
func (t *jobTable) start(spec jobSpec, stdio bool) (*job, error) {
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
	j.startTicks = procStartTicks(j.pid)
	t.jobs[spec.ID] = j
	t.mgr.activeJobs.Add(1)
	if !stdio {
		go func() { t.finish(j, exitCode(cmd)) }()
	}
	return j, nil
}

var (
	errDuplicate = errors.New("a job with this id is already running")
	errTooMany   = errors.New("too many jobs are running")
)

// finish records the end of a job.
func (t *jobTable) finish(j *job, code int) {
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
	if j.mode != "tracked" {
		t.mgr.activeJobs.Add(-1)
	}
}

// track lists a process another part of the server started (a git command), so that it shows on the Processes page
// and can be stopped. The returned function ends the entry.
func (t *jobTable) track(name, belongsTo string, cmd *exec.Cmd) func() {
	if cmd.Process == nil {
		return func() {}
	}
	t.mu.Lock()
	t.seq++
	id := "git-" + strconv.FormatInt(t.seq, 10)
	j := &job{spec: jobSpec{ID: id, Kind: "other", Name: name, BelongsTo: belongsTo}, mode: "tracked", cmd: cmd,
		pid: cmd.Process.Pid, startTicks: procStartTicks(cmd.Process.Pid), started: t.now()}
	t.jobs[id] = j
	t.mu.Unlock()
	return func() { t.finish(j, 0) }
}

// stop ends a job: with force at once, otherwise it is asked to end and killed when it has not after stopGrace.
// It returns false when there is no running job with this id (a job that has ended is never signalled).
func (t *jobTable) stop(id string, force bool) bool {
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
		killGroup(j.cmd, syscall.SIGKILL)
	} else {
		killGroup(j.cmd, syscall.SIGTERM)
	}
	j.mu.Unlock()
	if !force {
		go func() {
			time.Sleep(stopGrace)
			j.mu.Lock()
			if !j.exited {
				killGroup(j.cmd, syscall.SIGKILL)
			}
			j.mu.Unlock()
		}()
	}
	return true
}

// reap ends jobs whose lease ran out and forgets the ones that ended long ago.
func (t *jobTable) reap() {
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
		t.stop(id, false)
	}
}

// jobRow is one line of the list the app shows on the Processes page.
type jobRow struct {
	ID         string `json:"id"`
	Kind       string `json:"kind"`
	Name       string `json:"name"`
	BelongsTo  string `json:"belongsTo"`
	Pid        int    `json:"pid"`
	StartTicks uint64 `json:"startTicks"`
	StartedAt  int64  `json:"startedAt"`
	Status     string `json:"status"`
	ExitCode   int    `json:"exitCode"`
	RssKb      int64  `json:"rssKb"`
	HasLog     bool   `json:"hasLog"`
	Busy       bool   `json:"busy"`
}

// list is everything this server runs: its jobs, its terminal sessions and itself.
func (s *Server) listProcesses() []jobRow {
	rows := []jobRow{{
		ID: "server", Kind: "terminal-server", Name: "Terminal server", Pid: os.Getpid(), StartTicks: procStartTicks(os.Getpid()),
		StartedAt: s.started.UnixMilli(), Status: "running", RssKb: procRssKb(os.Getpid()),
	}}
	t := s.jobs
	t.mu.Lock()
	for _, j := range t.jobs {
		j.mu.Lock()
		exited, code := j.exited, j.code
		j.mu.Unlock()
		kind := j.spec.Kind
		if j.mode == "tracked" {
			kind = "job"
		}
		if kind == "other" {
			kind = "job"
		}
		row := jobRow{ID: "job:" + j.spec.ID, Kind: kind, Name: j.spec.Name, BelongsTo: j.spec.BelongsTo, Pid: j.pid,
			StartTicks: j.startTicks, StartedAt: j.started.UnixMilli(), Status: "running", ExitCode: code, HasLog: j.logPath != ""}
		if exited {
			row.Status = "exited"
		} else {
			row.RssKb = procRssKb(j.pid)
		}
		rows = append(rows, row)
	}
	t.mu.Unlock()
	for _, sess := range s.mgr.snapshotSessions() {
		sess.mu.Lock()
		exited, code, exitedAt := sess.exited, sess.exitStatus, sess.exitedAt
		sess.mu.Unlock()
		pid := sess.cmd.Process.Pid
		row := jobRow{ID: "session:" + sess.id, Kind: "terminal", Name: "Terminal " + sess.id, BelongsTo: sess.id, Pid: pid,
			StartTicks: procStartTicks(pid), StartedAt: sess.started.UnixMilli(), Status: "running", ExitCode: code}
		if exited {
			row.Status = "exited"
			_ = exitedAt
		} else {
			row.RssKb = procRssKb(pid)
			row.Busy = sess.busy()
		}
		rows = append(rows, row)
	}
	sort.Slice(rows, func(a, b int) bool { return rows[a].StartedAt < rows[b].StartedAt })
	return rows
}

// stopProcess stops something from the list by its id. The server itself is not stopped this way (it has /shutdown).
func (s *Server) stopProcess(id string, force bool) (found bool, err error) {
	switch {
	case id == "server":
		return false, errors.New("use /shutdown to stop the server")
	case strings.HasPrefix(id, "job:"):
		return s.jobs.stop(strings.TrimPrefix(id, "job:"), force), nil
	case strings.HasPrefix(id, "session:"):
		s.mgr.mu.Lock()
		sess := s.mgr.sessions[strings.TrimPrefix(id, "session:")]
		s.mgr.mu.Unlock()
		if sess == nil {
			return false, nil
		}
		if force {
			killGroup(sess.cmd, syscall.SIGKILL)
		}
		sess.close()
		return true, nil
	}
	return false, fmt.Errorf("unknown id")
}

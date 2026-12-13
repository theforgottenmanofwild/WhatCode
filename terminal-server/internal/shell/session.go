package shell

import (
	"encoding/json"
	"errors"
	"os"
	"os/exec"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"whatcode/terminal-server/internal/wire"
	"whatcode/terminal-server/internal/ws"
)

const (
	ringSize       = 256 * 1024
	maxSessions    = 64
	exitedKeep     = 5 * time.Minute
	pumpBufferSize = 32 * 1024
)

type spawnOpts struct {
	Cols, Rows int
	Cwd        string
	Shell      string
	Login      bool
}

// Session is one shell on its own pseudo terminal. It lives on when the app's connection drops, and keeps the last
// 256 KB of what it printed so the app can catch up when it comes back.
type Session struct {
	id  string
	mgr *Manager

	ptmx *os.File
	cmd  *exec.Cmd

	started    time.Time
	mu         sync.Mutex
	ring       *ring
	client     *ws.Conn
	exited     bool
	exitStatus int
	exitedAt   time.Time
	detachedAt time.Time
	gone       bool
}

func (m *Manager) spawn(id string, o spawnOpts) (*Session, error) {
	env := BuildEnv(m.baseEnv)
	shell := resolveShell(o.Shell, env)
	ptmx, cmd, err := startShell(shell, o.Login, env, resolveDir(o.Cwd, env), o.Cols, o.Rows)
	if err != nil {
		return nil, err
	}
	s := &Session{id: id, mgr: m, ptmx: ptmx, cmd: cmd, ring: newRing(ringSize), detachedAt: m.now(), started: m.now()}
	go s.pump()
	return s, nil
}

func (s *Session) pump() {
	buf := make([]byte, pumpBufferSize)
	for {
		n, err := s.ptmx.Read(buf)
		if n > 0 {
			s.mu.Lock()
			s.ring.write(buf[:n])
			if c := s.client; c != nil {
				if werr := c.WriteBinary(buf[:n]); werr != nil {
					s.client = nil
					s.detachedAt = s.mgr.now()
					go c.Close()
				}
			}
			s.mu.Unlock()
		}
		if err != nil {
			break
		}
	}
	code := ExitCode(s.cmd)
	s.mu.Lock()
	s.exited = true
	s.exitStatus = code
	s.exitedAt = s.mgr.now()
	if c := s.client; c != nil {
		_ = c.WriteText(wire.ExitMessage(code))
	}
	s.mu.Unlock()
	_ = s.ptmx.Close()
}

// attach connects [c] to the session: it is told what it missed, then gets everything new. A client that was
// connected before is dropped.
func (s *Session) attach(c *ws.Conn, created bool, cols, rows int, offset uint64, hasOffset bool) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.gone {
		return errors.New("session closed")
	}
	if old := s.client; old != nil && old != c {
		go old.Close()
	}
	if !s.exited {
		_ = setWinsize(s.ptmx, cols, rows)
	}
	mode, from, data := s.ring.replay(offset, hasOffset && !created)
	hello, _ := json.Marshal(map[string]any{
		"type": "hello", "session": s.id, "created": created, "replay": mode, "offset": from, "total": s.ring.total,
	})
	if err := c.WriteText(string(hello)); err != nil {
		return err
	}
	if len(data) > 0 {
		if err := c.WriteBinary(data); err != nil {
			return err
		}
	}
	if s.exited {
		_ = c.WriteText(wire.ExitMessage(s.exitStatus))
	}
	s.client = c
	return nil
}

// detach forgets [c] if it is still the connected client.
func (s *Session) detach(c *ws.Conn) {
	s.mu.Lock()
	if s.client == c {
		s.client = nil
		s.detachedAt = s.mgr.now()
	}
	s.mu.Unlock()
}

func (s *Session) input(p []byte) {
	s.mu.Lock()
	done := s.exited || s.gone
	s.mu.Unlock()
	if !done {
		_, _ = s.ptmx.Write(p)
	}
}

func (s *Session) resize(cols, rows int) {
	s.mu.Lock()
	done := s.exited || s.gone
	s.mu.Unlock()
	if !done {
		_ = setWinsize(s.ptmx, cols, rows)
	}
}

// busy is true while a command runs in the shell (something other than the shell itself has the terminal in front).
func (s *Session) busy() bool {
	s.mu.Lock()
	done := s.exited || s.gone
	s.mu.Unlock()
	if done {
		return false
	}
	pg, err := foregroundPgrp(s.ptmx)
	return err == nil && pg != s.cmd.Process.Pid
}

func (s *Session) hasClient() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.client != nil
}

// close ends the shell and forgets the session.
func (s *Session) close() {
	s.mu.Lock()
	if s.gone {
		s.mu.Unlock()
		return
	}
	s.gone = true
	c := s.client
	s.client = nil
	exited := s.exited
	s.mu.Unlock()
	s.mgr.remove(s)
	if c != nil {
		go c.Close()
	}
	if !exited {
		KillGroup(s.cmd, syscall.SIGHUP)
		go func() {
			time.Sleep(time.Second)
			KillGroup(s.cmd, syscall.SIGKILL)
		}()
	}
}

// Manager holds the sessions.
type Manager struct {
	baseEnv []string
	now     func() time.Time

	mu         sync.Mutex
	sessions   map[string]*Session
	lastActive time.Time
	// holds counts what keeps the server alive besides a terminal: an open file or git view, a running job.
	holds atomic.Int32
	// KeepSecs is how long a session nobody is connected to is kept; 0: for ever.
	KeepSecs atomic.Int64
}

// NewManager makes a manager whose shells start with env (Termux's own, see BuildEnv).
func NewManager(env []string) *Manager {
	m := &Manager{baseEnv: env, now: time.Now, sessions: map[string]*Session{}}
	m.lastActive = m.now()
	return m
}

// getOrCreate returns the session called [id], starting a shell if there is none.
func (m *Manager) getOrCreate(id string, o spawnOpts) (s *Session, created bool, err error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if s = m.sessions[id]; s != nil {
		return s, false, nil
	}
	if len(m.sessions) >= maxSessions {
		return nil, false, errors.New("too many sessions")
	}
	s, err = m.spawn(id, o)
	if err != nil {
		return nil, false, err
	}
	m.sessions[id] = s
	m.lastActive = m.now()
	return s, true, nil
}

func (m *Manager) remove(s *Session) {
	m.mu.Lock()
	if m.sessions[s.id] == s {
		delete(m.sessions, s.id)
	}
	m.lastActive = m.now()
	m.mu.Unlock()
}

// SessionInfo is what the list of processes shows about a session.
type SessionInfo struct {
	ID       string
	Pid      int
	Started  time.Time
	Exited   bool
	ExitCode int
	// Busy is true while a command runs in the shell.
	Busy bool
}

// Sessions is the sessions as they are now, for the list of processes.
func (m *Manager) Sessions() []SessionInfo {
	m.mu.Lock()
	list := make([]*Session, 0, len(m.sessions))
	for _, s := range m.sessions {
		list = append(list, s)
	}
	m.mu.Unlock()
	out := make([]SessionInfo, 0, len(list))
	for _, s := range list {
		s.mu.Lock()
		info := SessionInfo{ID: s.id, Pid: s.cmd.Process.Pid, Started: s.started, Exited: s.exited, ExitCode: s.exitStatus}
		s.mu.Unlock()
		info.Busy = !info.Exited && s.busy()
		out = append(out, info)
	}
	return out
}

// CloseSession ends the session called id, at once when force is set, and says whether there was one.
func (m *Manager) CloseSession(id string, force bool) bool {
	m.mu.Lock()
	s := m.sessions[id]
	m.mu.Unlock()
	if s == nil {
		return false
	}
	if force {
		KillGroup(s.cmd, syscall.SIGKILL)
	}
	s.close()
	return true
}

// Env is the environment the manager's shells start from, before BuildEnv.
func (m *Manager) Env() []string { return m.baseEnv }

// Hold keeps the server alive until the function it returns is called: an open file or git view and a running job
// do this, as a terminal does. The function may be called more than once.
func (m *Manager) Hold() (release func()) {
	m.holds.Add(1)
	var once sync.Once
	return func() { once.Do(func() { m.holds.Add(-1) }) }
}

// Count is the number of sessions.
func (m *Manager) Count() int {
	m.mu.Lock()
	defer m.mu.Unlock()
	return len(m.sessions)
}

// CloseAll ends every session and says how many there were.
func (m *Manager) CloseAll() int {
	m.mu.Lock()
	list := make([]*Session, 0, len(m.sessions))
	for _, s := range m.sessions {
		list = append(list, s)
	}
	m.mu.Unlock()
	for _, s := range list {
		s.close()
	}
	return len(list)
}

// Touch records that the server is in use.
func (m *Manager) Touch() {
	m.mu.Lock()
	m.lastActive = m.now()
	m.mu.Unlock()
}

// Reap closes the sessions nobody has come back to within the keep time and the ones that ended long ago. It
// returns true once the server has had no session and no client for [idle].
func (m *Manager) Reap(idle time.Duration) bool {
	now := m.now()
	keep := time.Duration(m.KeepSecs.Load()) * time.Second
	m.mu.Lock()
	list := make([]*Session, 0, len(m.sessions))
	for _, s := range m.sessions {
		list = append(list, s)
	}
	m.mu.Unlock()
	anyClient := false
	for _, s := range list {
		s.mu.Lock()
		hasClient := s.client != nil
		stale := (s.exited && now.Sub(s.exitedAt) > exitedKeep) ||
			(keep > 0 && s.client == nil && now.Sub(s.detachedAt) > keep)
		s.mu.Unlock()
		if hasClient {
			anyClient = true
		}
		if stale {
			s.close()
		}
	}
	m.mu.Lock()
	defer m.mu.Unlock()
	if len(m.sessions) > 0 || anyClient || m.holds.Load() > 0 {
		m.lastActive = now
		return false
	}
	return idle > 0 && now.Sub(m.lastActive) > idle
}

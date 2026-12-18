package shell

import (
	"errors"
	"math"
	"os"
	"os/exec"
	"strconv"
	"syscall"
	"unsafe"
)

// A pseudo terminal in plain Go (no cgo): open /dev/ptmx, unlock it, find the slave's name, and start the shell on
// the slave with its own session and that terminal as its controlling one. The ioctl numbers are the same on arm,
// arm64, x86 and x86_64 Linux.
const (
	tiocgptn   = 0x80045430
	tiocsptlck = 0x40045431
)

func ioctl(fd uintptr, req uintptr, arg unsafe.Pointer) error {
	if _, _, e := syscall.Syscall(syscall.SYS_IOCTL, fd, req, uintptr(arg)); e != 0 {
		return e
	}
	return nil
}

func openPTY() (master *os.File, slaveName string, err error) {
	m, err := os.OpenFile("/dev/ptmx", os.O_RDWR|syscall.O_NOCTTY, 0)
	if err != nil {
		return nil, "", err
	}
	var unlock int32
	if err = ioctl(m.Fd(), tiocsptlck, unsafe.Pointer(&unlock)); err != nil {
		m.Close()
		return nil, "", err
	}
	var n uint32
	if err = ioctl(m.Fd(), tiocgptn, unsafe.Pointer(&n)); err != nil {
		m.Close()
		return nil, "", err
	}
	return m, "/dev/pts/" + strconv.FormatUint(uint64(n), 10), nil
}

type winsize struct{ Row, Col, X, Y uint16 }

func setWinsize(f *os.File, cols, rows int) error {
	ws := winsize{Row: clampUint16(rows), Col: clampUint16(cols)}
	return ioctl(f.Fd(), syscall.TIOCSWINSZ, unsafe.Pointer(&ws))
}

// clampUint16 keeps a size from the app between 1 and 65535, so the conversion to uint16 cannot wrap.
func clampUint16(n int) uint16 {
	if n < 1 {
		return 1
	}
	if n > math.MaxUint16 {
		return math.MaxUint16
	}
	return uint16(n)
}

// startShell runs shell on a new pseudo terminal of the given size and returns the master side.
func startShell(shell string, login bool, env []string, dir string, cols, rows int) (*os.File, *exec.Cmd, error) {
	master, slaveName, err := openPTY()
	if err != nil {
		return nil, nil, err
	}
	if err := setWinsize(master, cols, rows); err != nil {
		master.Close()
		return nil, nil, err
	}
	slave, err := os.OpenFile(slaveName, os.O_RDWR|syscall.O_NOCTTY, 0)
	if err != nil {
		master.Close()
		return nil, nil, err
	}
	defer slave.Close()
	name := shell
	for i := len(shell) - 1; i >= 0; i-- {
		if shell[i] == '/' {
			name = shell[i+1:]
			break
		}
	}
	if login {
		name = "-" + name
	}
	if name == "" {
		master.Close()
		return nil, nil, errors.New("no shell")
	}
	cmd := &exec.Cmd{
		Path:        shell,
		Args:        []string{name},
		Env:         env,
		Dir:         dir,
		Stdin:       slave,
		Stdout:      slave,
		Stderr:      slave,
		SysProcAttr: &syscall.SysProcAttr{Setsid: true, Setctty: true},
	}
	if err := cmd.Start(); err != nil {
		master.Close()
		return nil, nil, err
	}
	return master, cmd, nil
}

// ExitCode waits for the command to end and gives its exit code, or 128 plus the signal that ended it.
func ExitCode(cmd *exec.Cmd) int {
	err := cmd.Wait()
	if cmd.ProcessState == nil {
		return -1
	}
	if ws, ok := cmd.ProcessState.Sys().(syscall.WaitStatus); ok && ws.Signaled() {
		return 128 + int(ws.Signal())
	}
	_ = err
	return cmd.ProcessState.ExitCode()
}

// KillGroup sends sig to the command's whole process group.
func KillGroup(cmd *exec.Cmd, sig syscall.Signal) {
	if cmd.Process != nil {
		if syscall.Kill(-cmd.Process.Pid, sig) != nil {
			_ = cmd.Process.Signal(sig)
		}
	}
}

const tiocgpgrp = 0x540F

// foregroundPgrp is the process group that has the terminal in front: the shell's own while it waits for a command,
// another while a command runs.
func foregroundPgrp(f *os.File) (int, error) {
	var pg int32
	if err := ioctl(f.Fd(), tiocgpgrp, unsafe.Pointer(&pg)); err != nil {
		return 0, err
	}
	return int(pg), nil
}

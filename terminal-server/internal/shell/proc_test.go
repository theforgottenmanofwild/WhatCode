package shell

import (
	"os"
	"testing"
)

func TestProcStartTicksIdentifiesAProcess(t *testing.T) {
	a := StartTicks(os.Getpid())
	if a == 0 {
		t.Skip("no /proc here")
	}
	if StartTicks(os.Getpid()) != a {
		t.Error("not stable")
	}
	if StartTicks(1<<22+12345) != 0 {
		t.Error("a process that is not there has a start time")
	}
	if RssKb(os.Getpid()) <= 0 {
		t.Error("no memory read")
	}
}

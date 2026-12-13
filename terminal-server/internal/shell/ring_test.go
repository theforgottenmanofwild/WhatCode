package shell

import (
	"bytes"
	"testing"
)

func TestRingKeepsEverythingWhileItFits(t *testing.T) {
	r := newRing(8)
	r.write([]byte("abc"))
	r.write([]byte("def"))
	mode, from, data := r.replay(0, false)
	if mode != replayFull || from != 0 || string(data) != "abcdef" {
		t.Fatalf("got %s %d %q", mode, from, data)
	}
}

func TestRingDropsTheOldestWhenFull(t *testing.T) {
	r := newRing(4)
	r.write([]byte("abcdef"))
	r.write([]byte("gh"))
	if r.total != 8 || r.oldest() != 4 {
		t.Fatalf("total %d oldest %d", r.total, r.oldest())
	}
	_, from, data := r.replay(0, false)
	if from != 4 || string(data) != "efgh" {
		t.Fatalf("got %d %q", from, data)
	}
}

func TestRingWrapAroundKeepsOrder(t *testing.T) {
	r := newRing(5)
	for _, s := range []string{"ab", "cd", "ef", "gh"} {
		r.write([]byte(s))
	}
	_, _, data := r.replay(0, false)
	if string(data) != "defgh" {
		t.Fatalf("got %q", data)
	}
}

func TestRingBigWriteKeepsTheTail(t *testing.T) {
	r := newRing(4)
	r.write([]byte("0123456789"))
	_, from, data := r.replay(0, false)
	if from != 6 || string(data) != "6789" {
		t.Fatalf("got %d %q", from, data)
	}
}

func TestReplayNoneWhenTheClientHasEverything(t *testing.T) {
	r := newRing(16)
	r.write([]byte("hello"))
	mode, from, data := r.replay(5, true)
	if mode != replayNone || from != 5 || len(data) != 0 {
		t.Fatalf("got %s %d %q", mode, from, data)
	}
}

func TestReplayPartialSendsOnlyWhatWasMissed(t *testing.T) {
	r := newRing(16)
	r.write([]byte("hello world"))
	mode, from, data := r.replay(6, true)
	if mode != replayPartial || from != 6 || string(data) != "world" {
		t.Fatalf("got %s %d %q", mode, from, data)
	}
}

func TestReplayFullWhenTheClientFellTooFarBehind(t *testing.T) {
	r := newRing(4)
	r.write([]byte("0123456789"))
	mode, from, data := r.replay(2, true)
	if mode != replayFull || from != 6 || string(data) != "6789" {
		t.Fatalf("got %s %d %q", mode, from, data)
	}
}

func TestReplayFullWhenTheClientIsAheadOfTheServer(t *testing.T) {
	r := newRing(8)
	r.write([]byte("abc"))
	mode, _, data := r.replay(99, true)
	if mode != replayFull || !bytes.Equal(data, []byte("abc")) {
		t.Fatalf("got %s %q", mode, data)
	}
}

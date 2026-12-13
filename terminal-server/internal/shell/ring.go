package shell

// ring keeps the last bytes a session printed, so a client that comes back can be given what it missed.
// total counts every byte ever written; a client remembers how many it has received and asks to continue from there.
type ring struct {
	buf   []byte
	start int // index of the oldest byte
	size  int // bytes held
	total uint64
}

func newRing(capacity int) *ring { return &ring{buf: make([]byte, capacity)} }

func (r *ring) write(p []byte) {
	r.total += uint64(len(p))
	c := len(r.buf)
	if len(p) >= c {
		copy(r.buf, p[len(p)-c:])
		r.start, r.size = 0, c
		return
	}
	for _, b := range p {
		end := (r.start + r.size) % c
		r.buf[end] = b
		if r.size < c {
			r.size++
		} else {
			r.start = (r.start + 1) % c
		}
	}
}

// oldest is the stream offset of the first byte still held.
func (r *ring) oldest() uint64 { return r.total - uint64(r.size) }

func (r *ring) copyFrom(offset uint64) []byte {
	skip := int(offset - r.oldest())
	out := make([]byte, 0, r.size-skip)
	c := len(r.buf)
	for i := skip; i < r.size; i++ {
		out = append(out, r.buf[(r.start+i)%c])
	}
	return out
}

// Replay modes sent to the client in the hello message.
const (
	replayNone    = "none"    // the client has everything
	replayPartial = "partial" // the bytes after the client's offset follow
	replayFull    = "full"    // the client must start its screen again: everything held follows
)

// replay says what a client that has received [offset] bytes needs, and the offset of the first byte it is sent.
func (r *ring) replay(offset uint64, hasOffset bool) (mode string, from uint64, data []byte) {
	if hasOffset && offset == r.total {
		return replayNone, r.total, nil
	}
	if hasOffset && offset >= r.oldest() && offset < r.total {
		return replayPartial, offset, r.copyFrom(offset)
	}
	return replayFull, r.oldest(), r.copyFrom(r.oldest())
}

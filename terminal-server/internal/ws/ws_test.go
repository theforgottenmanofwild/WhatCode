package ws

import (
	"bufio"
	"bytes"
	"io"
	"net"
	"testing"
)

// maskedFrame builds a frame the way a client sends it.
func maskedFrame(fin bool, op byte, payload []byte) []byte {
	var b bytes.Buffer
	first := op
	if fin {
		first |= 0x80
	}
	b.WriteByte(first)
	n := len(payload)
	switch {
	case n < 126:
		b.WriteByte(0x80 | byte(n))
	case n <= 0xffff:
		b.WriteByte(0x80 | 126)
		b.Write([]byte{byte(n >> 8), byte(n)})
	default:
		b.WriteByte(0x80 | 127)
		for i := 7; i >= 0; i-- {
			b.WriteByte(byte(uint64(n) >> (8 * uint(i))))
		}
	}
	mask := []byte{1, 2, 3, 4}
	b.Write(mask)
	for i, c := range payload {
		b.WriteByte(c ^ mask[i&3])
	}
	return b.Bytes()
}

// pipeConn is a Conn on one end of an in-memory connection, with the other end given back for the test to use.
func pipeConn() (*Conn, net.Conn) {
	a, b := net.Pipe()
	return &Conn{c: a, br: bufio.NewReader(a)}, b
}

func TestAcceptKeyMatchesTheRFCExample(t *testing.T) {
	if got := acceptKey("dGhlIHNhbXBsZSBub25jZQ=="); got != "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=" {
		t.Fatal(got)
	}
}

func TestReadsShortMediumAndLongMessages(t *testing.T) {
	for _, n := range []int{0, 5, 125, 126, 1000, 65535, 65536, 200000} {
		c, peer := pipeConn()
		payload := bytes.Repeat([]byte("x"), n)
		go peer.Write(maskedFrame(true, OpBinary, payload))
		op, data, err := c.ReadMessage()
		if err != nil || op != OpBinary || !bytes.Equal(data, payload) {
			t.Fatalf("n=%d: op %d len %d err %v", n, op, len(data), err)
		}
		peer.Close()
		c.c.Close()
	}
}

func TestJoinsFragmentedMessages(t *testing.T) {
	c, peer := pipeConn()
	go func() {
		peer.Write(maskedFrame(false, OpText, []byte("hel")))
		peer.Write(maskedFrame(true, OpCont, []byte("lo")))
	}()
	op, data, err := c.ReadMessage()
	if err != nil || op != OpText || string(data) != "hello" {
		t.Fatalf("got %d %q %v", op, data, err)
	}
}

func TestAnswersPingWithPongAndKeepsReading(t *testing.T) {
	c, peer := pipeConn()
	got := make(chan []byte, 1)
	go func() {
		peer.Write(maskedFrame(true, OpPing, []byte("hi")))
		reply := make([]byte, 4)
		io.ReadFull(peer, reply)
		got <- reply
		peer.Write(maskedFrame(true, OpText, []byte("after")))
	}()
	op, data, err := c.ReadMessage()
	if err != nil || op != OpText || string(data) != "after" {
		t.Fatalf("got %d %q %v", op, data, err)
	}
	if r := <-got; r[0] != 0x80|OpPong || r[1] != 2 || string(r[2:]) != "hi" {
		t.Fatalf("pong %v", r)
	}
}

func TestCloseFrameEndsTheReading(t *testing.T) {
	c, peer := pipeConn()
	go func() {
		peer.Write(maskedFrame(true, OpClose, nil))
		io.Copy(io.Discard, peer)
	}()
	if _, _, err := c.ReadMessage(); err != io.EOF {
		t.Fatalf("err %v", err)
	}
}

func TestRefusesAnUnmaskedFrame(t *testing.T) {
	c, peer := pipeConn()
	go peer.Write([]byte{0x81, 0x02, 'h', 'i'})
	if _, _, err := c.ReadMessage(); err != errProtocol {
		t.Fatalf("err %v", err)
	}
}

func TestRefusesATooBigFrame(t *testing.T) {
	c, peer := pipeConn()
	go peer.Write([]byte{0x82, 0x80 | 127, 0, 0, 0, 0, 0xff, 0xff, 0xff, 0xff})
	if _, _, err := c.ReadMessage(); err != errTooBig {
		t.Fatalf("err %v", err)
	}
}

func TestRefusesALongControlFrame(t *testing.T) {
	c, peer := pipeConn()
	go peer.Write(maskedFrame(true, OpPing, bytes.Repeat([]byte("x"), 126)))
	if _, _, err := c.ReadMessage(); err != errProtocol {
		t.Fatalf("err %v", err)
	}
}

func TestWritesFramesWithTheRightLengthForm(t *testing.T) {
	for _, n := range []int{3, 126, 70000} {
		c, peer := pipeConn()
		payload := bytes.Repeat([]byte("y"), n)
		go c.WriteBinary(payload)
		var head [2]byte
		io.ReadFull(peer, head[:])
		if head[0] != 0x80|OpBinary {
			t.Fatalf("first byte %x", head[0])
		}
		var length int
		switch head[1] {
		case 126:
			var b [2]byte
			io.ReadFull(peer, b[:])
			length = int(b[0])<<8 | int(b[1])
		case 127:
			var b [8]byte
			io.ReadFull(peer, b[:])
			for _, x := range b {
				length = length<<8 | int(x)
			}
		default:
			length = int(head[1])
		}
		body := make([]byte, length)
		io.ReadFull(peer, body)
		if length != n || !bytes.Equal(body, payload) {
			t.Fatalf("n=%d got %d", n, length)
		}
	}
}

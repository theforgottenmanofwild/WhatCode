// Package fsview is the file view of the server: the files the Termux user can reach, listed, read, written, copied,
// moved, deleted and kept in a Trash, answered one JSON request at a time over a WebSocket.
package fsview

import (
	"encoding/base64"
	"encoding/json"
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"strings"
	"syscall"

	"whatcode/terminal-server/internal/wire"
)

// The file view: the files the Termux user can reach, over a WebSocket of its own (/fs). The app
// sends one JSON request per message, {"id":1,"op":"list","path":"/some/folder"}, and gets one JSON answer with the
// same id, {"id":1,"ok":true,...} or {"id":1,"ok":false,"code":"denied","error":"..."}. Listing and reading change
// nothing; the requests that do are in edit.go and trash.go.

const (
	maxListEntries = 20000
	defaultChunk   = 256 << 10
	maxChunk       = 512 << 10
)

// Config is where Termux lives, which the app shows as the places to start from.
type Config struct {
	home    string
	prefix  string
	tmp     string
	version string // the server's version, which the info request gives back
	live    Live   // the server, which the view tells that it is in use
}

// NewConfig finds Termux's home, prefix and temporary folder from the server's own environment.
func NewConfig(version string, live Live) Config {
	home := os.Getenv("HOME")
	if home == "" {
		home, _ = os.UserHomeDir()
	}
	prefix := os.Getenv("PREFIX")
	if prefix == "" && home != "" {
		prefix = filepath.Join(filepath.Dir(home), "usr")
	}
	tmp := os.Getenv("TMPDIR")
	if tmp == "" && prefix != "" {
		tmp = filepath.Join(prefix, "tmp")
	}
	return Config{home: home, prefix: prefix, tmp: tmp, version: version, live: live}
}

type fsRequest struct {
	ID     int64  `json:"id"`
	Op     string `json:"op"`
	Path   string `json:"path"`
	Offset int64  `json:"offset"`
	Length int64  `json:"length"`

	// Used by the requests that change things (see edit.go).
	Data     string `json:"data"`
	Dest     string `json:"dest"`
	Clash    string `json:"clash"`
	Mode     string `json:"mode"`
	Dir      bool   `json:"dir"`
	Truncate bool   `json:"truncate"`
	Upload   string `json:"upload"`
	Commit   bool   `json:"commit"`
	Expect   int64  `json:"expect"`
	Item     string `json:"item"`
}

type fsEntry struct {
	Name       string `json:"name"`
	Kind       string `json:"kind"`
	Size       int64  `json:"size"`
	Modified   int64  `json:"modified"`
	Mode       string `json:"mode"`
	Target     string `json:"target,omitempty"`
	TargetKind string `json:"targetKind,omitempty"`
	Owner      int    `json:"uid"`
}

// Resolve gives the absolute, cleaned path a request means: an empty path or ~ is the home folder, and ~/x is inside it.
func (c Config) Resolve(p string) (string, *wire.Failure) {
	if strings.ContainsRune(p, 0) {
		return "", wire.Fail("bad", "A path cannot hold a NUL character")
	}
	switch {
	case p == "" || p == "~":
		p = c.home
	case strings.HasPrefix(p, "~/"):
		p = filepath.Join(c.home, p[2:])
	}
	if p == "" || !filepath.IsAbs(p) {
		return "", wire.Fail("bad", "The path must start with /")
	}
	return filepath.Clean(p), nil
}

func modeString(m fs.FileMode) string {
	const letters = "rwxrwxrwx"
	out := []byte("---------")
	for i := 0; i < 9; i++ {
		if m.Perm()&(1<<uint(8-i)) != 0 {
			out[i] = letters[i]
		}
	}
	if m&fs.ModeSetuid != 0 {
		out[2] = map[bool]byte{true: 's', false: 'S'}[out[2] == 'x']
	}
	if m&fs.ModeSetgid != 0 {
		out[5] = map[bool]byte{true: 's', false: 'S'}[out[5] == 'x']
	}
	if m&fs.ModeSticky != 0 {
		out[8] = map[bool]byte{true: 't', false: 'T'}[out[8] == 'x']
	}
	return string(out)
}

func kindOf(m fs.FileMode) string {
	switch {
	case m&fs.ModeSymlink != 0:
		return "link"
	case m.IsDir():
		return "dir"
	case m.IsRegular():
		return "file"
	}
	return "other"
}

// describe fills in an entry from what lstat said, and for a link, what it points to.
func describe(name, full string, info fs.FileInfo) fsEntry {
	e := fsEntry{
		Name: name, Kind: kindOf(info.Mode()), Size: info.Size(), Modified: info.ModTime().UnixMilli(),
		Mode: modeString(info.Mode()),
	}
	if st, ok := info.Sys().(*syscall.Stat_t); ok {
		e.Owner = int(st.Uid)
	}
	if e.Kind == "link" {
		if t, err := os.Readlink(full); err == nil {
			e.Target = t
		}
		if ti, err := os.Stat(full); err == nil {
			e.TargetKind = kindOf(ti.Mode())
			e.Size = ti.Size()
		} else {
			e.TargetKind = "missing"
		}
	}
	return e
}

func (c Config) list(path string) (map[string]any, *wire.Failure) {
	dir, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	f, err := os.Open(dir)
	if err != nil {
		return nil, wire.Failed(err)
	}
	defer f.Close()
	if st, err := f.Stat(); err != nil {
		return nil, wire.Failed(err)
	} else if !st.IsDir() {
		return nil, wire.Fail("notdir", "Not a folder")
	}
	entries := make([]fsEntry, 0, 64)
	truncated := false
	for {
		batch, err := f.ReadDir(256)
		for _, de := range batch {
			if len(entries) >= maxListEntries {
				truncated = true
				break
			}
			info, ierr := de.Info()
			if ierr != nil {
				// Gone between the listing and now: leave it out.
				continue
			}
			entries = append(entries, describe(de.Name(), filepath.Join(dir, de.Name()), info))
		}
		if truncated || err != nil {
			if err != nil && err != io.EOF {
				return nil, wire.Failed(err)
			}
			break
		}
	}
	return map[string]any{"path": dir, "entries": entries, "truncated": truncated}, nil
}

func (c Config) stat(path string) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	info, err := os.Lstat(full)
	if err != nil {
		return nil, wire.Failed(err)
	}
	name := filepath.Base(full)
	return map[string]any{"path": full, "entry": describe(name, full, info)}, nil
}

func (c Config) read(path string, offset, length int64) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	if offset < 0 {
		offset = 0
	}
	if length <= 0 {
		length = defaultChunk
	}
	if length > maxChunk {
		length = maxChunk
	}
	// Look before opening: opening a pipe with nobody on the other end would wait for ever.
	if pre, err := os.Stat(full); err != nil {
		return nil, wire.Failed(err)
	} else if pre.IsDir() {
		return nil, wire.Fail("isdir", "This is a folder")
	} else if !pre.Mode().IsRegular() {
		// A device, a pipe or a socket could block for ever or never end.
		return nil, wire.Fail("special", "This is not a regular file")
	}
	f, err := os.OpenFile(full, os.O_RDONLY|syscall.O_NONBLOCK, 0)
	if err != nil {
		return nil, wire.Failed(err)
	}
	defer f.Close()
	st, err := f.Stat()
	if err != nil {
		return nil, wire.Failed(err)
	}
	if !st.Mode().IsRegular() {
		return nil, wire.Fail("special", "This is not a regular file")
	}
	buf := make([]byte, length)
	n, err := f.ReadAt(buf, offset)
	if err != nil && err != io.EOF {
		return nil, wire.Failed(err)
	}
	buf = buf[:n]
	eof := err == io.EOF || (st.Size() > 0 && offset+int64(n) >= st.Size())
	return map[string]any{
		"path": full, "size": st.Size(), "offset": offset, "length": n, "eof": eof,
		"data": base64.StdEncoding.EncodeToString(buf),
		// When the file was last changed, for a later save to check against.
		"modified": st.ModTime().UnixMilli(),
	}, nil
}

func (c Config) info() map[string]any {
	return map[string]any{"home": c.home, "prefix": c.prefix, "tmp": c.tmp, "version": c.version}
}

// answer handles one request and returns the JSON to send back.
func (c Config) answer(raw []byte) []byte {
	var req fsRequest
	if err := json.Unmarshal(raw, &req); err != nil {
		return wire.EncodeReply(0, nil, wire.Fail("bad", "Not a request"))
	}
	var out map[string]any
	var bad *wire.Failure
	switch strings.ToLower(req.Op) {
	case "info":
		out = c.info()
	case "list":
		out, bad = c.list(req.Path)
	case "stat":
		out, bad = c.stat(req.Path)
	case "read":
		out, bad = c.read(req.Path, req.Offset, req.Length)
	case "write":
		out, bad = c.write(req)
	case "abort":
		out, bad = c.abort(req.Path, req.Upload)
	case "create":
		out, bad = c.create(req.Path, req.Dir)
	case "move":
		out, bad = c.move(req.Path, req.Dest, parseClash(req.Clash))
	case "copy":
		out, bad = c.copy(req.Path, req.Dest, parseClash(req.Clash))
	case "delete":
		out, bad = c.remove(req.Path)
	case "chmod":
		out, bad = c.chmod(req.Path, req.Mode)
	case "trash":
		out, bad = c.trash(req.Path)
	case "trashlist":
		out = c.trashList()
	case "restore":
		out, bad = c.restore(req.Item, req.Dest, parseClash(req.Clash))
	case "trashdelete":
		out, bad = c.trashDelete(req.Item)
	default:
		bad = wire.Fail("bad", "Unknown request")
	}
	return wire.EncodeReply(req.ID, out, bad)
}

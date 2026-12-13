package fsview

import (
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"

	"whatcode/terminal-server/internal/wire"
)

// The changing half of the file view: writing a file, making folders, renaming, copying, deleting and, in trash.go, the Trash. They
// use the same requests as listing and reading (see view.go). Saving a file is done in pieces into a part file next to
// it, and only the last piece (commit) puts it in place with a rename, so a dropped connection never leaves a half
// written file where the real one was, and the file keeps its permissions.

const partMarker = ".wcpart."

// clash says what to do when the name a copy, move or restore wants is already taken.
type clash string

const (
	clashFail     clash = "fail"
	clashReplace  clash = "replace"
	clashKeepBoth clash = "keepboth"
)

func parseClash(s string) clash {
	switch clash(strings.ToLower(s)) {
	case clashReplace:
		return clashReplace
	case clashKeepBoth:
		return clashKeepBoth
	}
	return clashFail
}

// protected says whether p is a place that must never be deleted or moved away, whoever asks: the root of the phone,
// Termux's home folder and Termux's own system folder.
func (c Config) protected(p string) bool {
	if p == "/" || p == c.home || p == c.prefix {
		return true
	}
	return filepath.Base(p) == trashFolder && filepath.Dir(p) == c.home
}

// freeName gives "name (1).ext", "name (2).ext" ... for the first one that does not exist in dir.
func freeName(dir, name string) string {
	ext := filepath.Ext(name)
	base := strings.TrimSuffix(name, ext)
	if base == "" {
		base, ext = name, ""
	}
	for i := 1; ; i++ {
		cand := fmt.Sprintf("%s (%d)%s", base, i, ext)
		if _, err := os.Lstat(filepath.Join(dir, cand)); errors.Is(err, fs.ErrNotExist) {
			return cand
		}
	}
}

// target works out the final path for something put at dest, and clears the way when the clash says replace.
func (c Config) target(dest string, how clash, source string) (string, *wire.Failure) {
	if _, err := os.Lstat(dest); err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return dest, nil
		}
		return "", wire.Failed(err)
	}
	switch how {
	case clashKeepBoth:
		return filepath.Join(filepath.Dir(dest), freeName(filepath.Dir(dest), filepath.Base(dest))), nil
	case clashReplace:
		if dest == source {
			return dest, nil
		}
		if c.protected(dest) {
			return "", wire.Fail("protected", "This place cannot be replaced")
		}
		// Clearing away a folder that holds what is being put there would delete it too.
		if source != "" && inside(source, dest) {
			return "", wire.Fail("inside", "A folder cannot be replaced by something inside it")
		}
		if err := os.RemoveAll(dest); err != nil {
			return "", wire.Failed(err)
		}
		return dest, nil
	}
	return "", wire.Fail("exists", "Something with this name is already there")
}

// followLinks gives the file a link leads to, so that saving through a link changes that file and the link stays a
// link. A path that leads nowhere yet is given back as it is.
func followLinks(full string) string {
	if real, err := filepath.EvalSymlinks(full); err == nil {
		return real
	}
	return full
}

// partPath is the part file a save with this token writes into.
func partPath(full, token string) string {
	return filepath.Join(filepath.Dir(full), "."+filepath.Base(full)+partMarker+token)
}

func validToken(t string) bool {
	if t == "" || len(t) > 40 {
		return false
	}
	for _, r := range t {
		if !(r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' || r == '-' || r == '_') {
			return false
		}
	}
	return true
}

// write puts one piece of data into a file. With an upload token the piece goes into a part file, and commit puts the
// part file in place of the real file, failing with "changed" if the real file is no longer as it was when the person
// opened it (expect is its modified time in milliseconds, 0 for no check). With no token the piece is written into the
// file itself at offset, which makes it if it is not there (and cuts it to nothing first when truncate is set).
func (c Config) write(r fsRequest) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(r.Path)
	if bad != nil {
		return nil, bad
	}
	full = followLinks(full)
	data, err := base64.StdEncoding.DecodeString(r.Data)
	if err != nil {
		return nil, wire.Fail("bad", "The data is not valid base64")
	}
	if int64(len(data)) > maxChunk {
		return nil, wire.Fail("bad", "The piece is too big")
	}
	if r.Offset < 0 {
		return nil, wire.Fail("bad", "The offset is below zero")
	}
	if st, err := os.Lstat(full); err == nil && st.IsDir() {
		return nil, wire.Fail("isdir", "This is a folder")
	}
	dest := full
	if r.Upload != "" {
		if !validToken(r.Upload) {
			return nil, wire.Fail("bad", "The upload token is not valid")
		}
		dest = partPath(full, r.Upload)
	}
	flags := os.O_WRONLY | os.O_CREATE
	if r.Offset == 0 && (r.Truncate || r.Upload != "") {
		flags |= os.O_TRUNC
	}
	// A part file is made fresh at its first piece, with the permissions of the file it will replace.
	perm := os.FileMode(0o644)
	if st, err := os.Stat(full); err == nil {
		perm = st.Mode().Perm()
	}
	if r.Mode != "" {
		if m, err := strconv.ParseUint(r.Mode, 8, 32); err == nil {
			perm = os.FileMode(m).Perm()
		}
	}
	f, err := os.OpenFile(dest, flags, perm)
	if err != nil {
		return nil, wire.Failed(err)
	}
	if len(data) > 0 {
		if _, err := f.WriteAt(data, r.Offset); err != nil {
			f.Close()
			if r.Upload != "" {
				os.Remove(dest)
			}
			return nil, wire.Failed(err)
		}
	}
	if err := f.Close(); err != nil {
		return nil, wire.Failed(err)
	}
	out := map[string]any{"path": full}
	if r.Upload == "" || !r.Commit {
		return out, nil
	}
	if r.Expect != 0 {
		if st, err := os.Stat(full); err == nil && st.ModTime().UnixMilli() != r.Expect {
			os.Remove(dest)
			return nil, wire.Fail("changed", "The file was changed after it was opened")
		}
	}
	// The part file was made with the person's umask; the saved file keeps the permissions the old one had.
	if st, err := os.Stat(full); err == nil {
		os.Chmod(dest, st.Mode().Perm())
	}
	if err := os.Rename(dest, full); err != nil {
		os.Remove(dest)
		return nil, wire.Failed(err)
	}
	if st, err := os.Stat(full); err == nil {
		out["modified"] = st.ModTime().UnixMilli()
		out["size"] = st.Size()
	}
	return out, nil
}

// abort throws away the part file of a save that is not going to finish.
func (c Config) abort(path, token string) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	if !validToken(token) {
		return nil, wire.Fail("bad", "The upload token is not valid")
	}
	full = followLinks(full)
	if err := os.Remove(partPath(full, token)); err != nil && !errors.Is(err, fs.ErrNotExist) {
		return nil, wire.Failed(err)
	}
	return map[string]any{"path": full}, nil
}

// create makes a new empty file, or with dir a new folder (and the folders above it that are missing).
func (c Config) create(path string, dir bool) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	if dir {
		if _, err := os.Lstat(full); err == nil {
			return nil, wire.Fail("exists", "Something with this name is already there")
		}
		if err := os.MkdirAll(full, 0o755); err != nil {
			return nil, wire.Failed(err)
		}
		return map[string]any{"path": full}, nil
	}
	f, err := os.OpenFile(full, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o644)
	if err != nil {
		if errors.Is(err, fs.ErrExist) {
			return nil, wire.Fail("exists", "Something with this name is already there")
		}
		return nil, wire.Failed(err)
	}
	f.Close()
	return map[string]any{"path": full}, nil
}

// inside is true when p is dir itself or something under it.
func inside(p, dir string) bool {
	return p == dir || strings.HasPrefix(p, strings.TrimSuffix(dir, "/")+"/")
}

// move renames path to dest. Across two disks, where a rename is not possible, it copies and then deletes.
func (c Config) move(path, dest string, how clash) (map[string]any, *wire.Failure) {
	src, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	dst, bad := c.Resolve(dest)
	if bad != nil {
		return nil, bad
	}
	if c.protected(src) {
		return nil, wire.Fail("protected", "This place cannot be moved")
	}
	if _, err := os.Lstat(src); err != nil {
		return nil, wire.Failed(err)
	}
	if src == dst {
		return map[string]any{"path": dst}, nil
	}
	if inside(dst, src) {
		return nil, wire.Fail("inside", "A folder cannot be moved into itself")
	}
	final, bad := c.target(dst, how, src)
	if bad != nil {
		return nil, bad
	}
	if err := os.Rename(src, final); err != nil {
		if !errors.Is(err, syscall.EXDEV) {
			return nil, wire.Failed(err)
		}
		if err := copyTree(src, final); err != nil {
			os.RemoveAll(final)
			return nil, wire.Failed(err)
		}
		if err := os.RemoveAll(src); err != nil {
			return nil, wire.Failed(err)
		}
	}
	return map[string]any{"path": final}, nil
}

// copy copies a file or a whole folder to dest.
func (c Config) copy(path, dest string, how clash) (map[string]any, *wire.Failure) {
	src, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	dst, bad := c.Resolve(dest)
	if bad != nil {
		return nil, bad
	}
	if _, err := os.Lstat(src); err != nil {
		return nil, wire.Failed(err)
	}
	if dst != src && inside(dst, src) {
		return nil, wire.Fail("inside", "A folder cannot be copied into itself")
	}
	// Copying a file onto itself makes a second copy beside it, as the explorer does.
	if src == dst && how == clashReplace {
		how = clashKeepBoth
	}
	final, bad := c.target(dst, how, src)
	if bad != nil {
		return nil, bad
	}
	if err := copyTree(src, final); err != nil {
		os.RemoveAll(final)
		return nil, wire.Failed(err)
	}
	return map[string]any{"path": final}, nil
}

// copyTree copies a file, a link (as a link) or a folder with everything in it, keeping the permissions.
func copyTree(src, dst string) error {
	st, err := os.Lstat(src)
	if err != nil {
		return err
	}
	switch {
	case st.Mode()&fs.ModeSymlink != 0:
		to, err := os.Readlink(src)
		if err != nil {
			return err
		}
		return os.Symlink(to, dst)
	case st.IsDir():
		if err := os.Mkdir(dst, st.Mode().Perm()|0o700); err != nil {
			return err
		}
		entries, err := os.ReadDir(src)
		if err != nil {
			return err
		}
		for _, e := range entries {
			if err := copyTree(filepath.Join(src, e.Name()), filepath.Join(dst, e.Name())); err != nil {
				return err
			}
		}
		return os.Chmod(dst, st.Mode().Perm())
	case st.Mode().IsRegular():
		in, err := os.Open(src)
		if err != nil {
			return err
		}
		defer in.Close()
		out, err := os.OpenFile(dst, os.O_WRONLY|os.O_CREATE|os.O_EXCL, st.Mode().Perm()|0o200)
		if err != nil {
			return err
		}
		if _, err := io.Copy(out, in); err != nil {
			out.Close()
			return err
		}
		if err := out.Close(); err != nil {
			return err
		}
		return os.Chmod(dst, st.Mode().Perm())
	}
	// A device, a pipe or a socket is not copied.
	return &fs.PathError{Op: "copy", Path: src, Err: errors.New("not a regular file")}
}

// remove deletes a file or a folder with everything in it, for good.
func (c Config) remove(path string) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	if c.protected(full) {
		return nil, wire.Fail("protected", "This place cannot be deleted")
	}
	if _, err := os.Lstat(full); err != nil {
		return nil, wire.Failed(err)
	}
	if err := os.RemoveAll(full); err != nil {
		return nil, wire.Failed(err)
	}
	return map[string]any{"path": full}, nil
}

// chmod sets the permissions of a file or folder from an octal text such as 755.
func (c Config) chmod(path, mode string) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	m, err := strconv.ParseUint(mode, 8, 32)
	if err != nil || m > 0o7777 {
		return nil, wire.Fail("bad", "The permissions must be octal digits such as 644")
	}
	if err := os.Chmod(full, os.FileMode(m).Perm()); err != nil {
		return nil, wire.Failed(err)
	}
	return map[string]any{"path": full}, nil
}

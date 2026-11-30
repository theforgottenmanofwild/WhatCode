package main

import (
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// The changing half of the file view: writing a file, making folders, renaming, copying, deleting and the Trash. They
// use the same requests as listing and reading (see fs.go). Saving a file is done in pieces into a part file next to
// it, and only the last piece (commit) puts it in place with a rename, so a dropped connection never leaves a half
// written file where the real one was, and the file keeps its permissions.

const (
	trashFolder = ".WhatCodeTrash"
	trashIndex  = "trash_index.tsv"
	partMarker  = ".wcpart."
)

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
func (c fsConfig) protected(p string) bool {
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
func (c fsConfig) target(dest string, how clash, source string) (string, *fsFailure) {
	if _, err := os.Lstat(dest); err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return dest, nil
		}
		return "", failure(err)
	}
	switch how {
	case clashKeepBoth:
		return filepath.Join(filepath.Dir(dest), freeName(filepath.Dir(dest), filepath.Base(dest))), nil
	case clashReplace:
		if dest == source {
			return dest, nil
		}
		if c.protected(dest) {
			return "", &fsFailure{"protected", "This place cannot be replaced"}
		}
		// Clearing away a folder that holds what is being put there would delete it too.
		if source != "" && inside(source, dest) {
			return "", &fsFailure{"inside", "A folder cannot be replaced by something inside it"}
		}
		if err := os.RemoveAll(dest); err != nil {
			return "", failure(err)
		}
		return dest, nil
	}
	return "", &fsFailure{"exists", "Something with this name is already there"}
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
func (c fsConfig) write(r fsRequest) (map[string]any, *fsFailure) {
	full, bad := c.resolve(r.Path)
	if bad != nil {
		return nil, bad
	}
	full = followLinks(full)
	data, err := base64.StdEncoding.DecodeString(r.Data)
	if err != nil {
		return nil, &fsFailure{"bad", "The data is not valid base64"}
	}
	if int64(len(data)) > maxChunk {
		return nil, &fsFailure{"bad", "The piece is too big"}
	}
	if r.Offset < 0 {
		return nil, &fsFailure{"bad", "The offset is below zero"}
	}
	if st, err := os.Lstat(full); err == nil && st.IsDir() {
		return nil, &fsFailure{"isdir", "This is a folder"}
	}
	dest := full
	if r.Upload != "" {
		if !validToken(r.Upload) {
			return nil, &fsFailure{"bad", "The upload token is not valid"}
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
		return nil, failure(err)
	}
	if len(data) > 0 {
		if _, err := f.WriteAt(data, r.Offset); err != nil {
			f.Close()
			if r.Upload != "" {
				os.Remove(dest)
			}
			return nil, failure(err)
		}
	}
	if err := f.Close(); err != nil {
		return nil, failure(err)
	}
	out := map[string]any{"path": full}
	if r.Upload == "" || !r.Commit {
		return out, nil
	}
	if r.Expect != 0 {
		if st, err := os.Stat(full); err == nil && st.ModTime().UnixMilli() != r.Expect {
			os.Remove(dest)
			return nil, &fsFailure{"changed", "The file was changed after it was opened"}
		}
	}
	// The part file was made with the person's umask; the saved file keeps the permissions the old one had.
	if st, err := os.Stat(full); err == nil {
		os.Chmod(dest, st.Mode().Perm())
	}
	if err := os.Rename(dest, full); err != nil {
		os.Remove(dest)
		return nil, failure(err)
	}
	if st, err := os.Stat(full); err == nil {
		out["modified"] = st.ModTime().UnixMilli()
		out["size"] = st.Size()
	}
	return out, nil
}

// abort throws away the part file of a save that is not going to finish.
func (c fsConfig) abort(path, token string) (map[string]any, *fsFailure) {
	full, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	if !validToken(token) {
		return nil, &fsFailure{"bad", "The upload token is not valid"}
	}
	full = followLinks(full)
	if err := os.Remove(partPath(full, token)); err != nil && !errors.Is(err, fs.ErrNotExist) {
		return nil, failure(err)
	}
	return map[string]any{"path": full}, nil
}

// create makes a new empty file, or with dir a new folder (and the folders above it that are missing).
func (c fsConfig) create(path string, dir bool) (map[string]any, *fsFailure) {
	full, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	if dir {
		if _, err := os.Lstat(full); err == nil {
			return nil, &fsFailure{"exists", "Something with this name is already there"}
		}
		if err := os.MkdirAll(full, 0o755); err != nil {
			return nil, failure(err)
		}
		return map[string]any{"path": full}, nil
	}
	f, err := os.OpenFile(full, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o644)
	if err != nil {
		if errors.Is(err, fs.ErrExist) {
			return nil, &fsFailure{"exists", "Something with this name is already there"}
		}
		return nil, failure(err)
	}
	f.Close()
	return map[string]any{"path": full}, nil
}

// inside is true when p is dir itself or something under it.
func inside(p, dir string) bool {
	return p == dir || strings.HasPrefix(p, strings.TrimSuffix(dir, "/")+"/")
}

// move renames path to dest. Across two disks, where a rename is not possible, it copies and then deletes.
func (c fsConfig) move(path, dest string, how clash) (map[string]any, *fsFailure) {
	src, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	dst, bad := c.resolve(dest)
	if bad != nil {
		return nil, bad
	}
	if c.protected(src) {
		return nil, &fsFailure{"protected", "This place cannot be moved"}
	}
	if _, err := os.Lstat(src); err != nil {
		return nil, failure(err)
	}
	if src == dst {
		return map[string]any{"path": dst}, nil
	}
	if inside(dst, src) {
		return nil, &fsFailure{"inside", "A folder cannot be moved into itself"}
	}
	final, bad := c.target(dst, how, src)
	if bad != nil {
		return nil, bad
	}
	if err := os.Rename(src, final); err != nil {
		if !errors.Is(err, syscall.EXDEV) {
			return nil, failure(err)
		}
		if err := copyTree(src, final); err != nil {
			os.RemoveAll(final)
			return nil, failure(err)
		}
		if err := os.RemoveAll(src); err != nil {
			return nil, failure(err)
		}
	}
	return map[string]any{"path": final}, nil
}

// copy copies a file or a whole folder to dest.
func (c fsConfig) copy(path, dest string, how clash) (map[string]any, *fsFailure) {
	src, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	dst, bad := c.resolve(dest)
	if bad != nil {
		return nil, bad
	}
	if _, err := os.Lstat(src); err != nil {
		return nil, failure(err)
	}
	if dst != src && inside(dst, src) {
		return nil, &fsFailure{"inside", "A folder cannot be copied into itself"}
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
		return nil, failure(err)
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
func (c fsConfig) remove(path string) (map[string]any, *fsFailure) {
	full, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	if c.protected(full) {
		return nil, &fsFailure{"protected", "This place cannot be deleted"}
	}
	if _, err := os.Lstat(full); err != nil {
		return nil, failure(err)
	}
	if err := os.RemoveAll(full); err != nil {
		return nil, failure(err)
	}
	return map[string]any{"path": full}, nil
}

// chmod sets the permissions of a file or folder from an octal text such as 755.
func (c fsConfig) chmod(path, mode string) (map[string]any, *fsFailure) {
	full, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	m, err := strconv.ParseUint(mode, 8, 32)
	if err != nil || m > 0o7777 {
		return nil, &fsFailure{"bad", "The permissions must be octal digits such as 644"}
	}
	if err := os.Chmod(full, os.FileMode(m).Perm()); err != nil {
		return nil, failure(err)
	}
	return map[string]any{"path": full}, nil
}

// ------------------------------------------------------------------ the Trash

type trashItem struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	Original string `json:"original"`
	Deleted  int64  `json:"deleted"`
	Dir      bool   `json:"dir"`
}

func (c fsConfig) trashRoot() string { return filepath.Join(c.home, trashFolder) }

func escapeField(s string) string {
	s = strings.ReplaceAll(s, `\`, `\\`)
	s = strings.ReplaceAll(s, "\t", `\t`)
	return strings.ReplaceAll(s, "\n", `\n`)
}

func unescapeField(s string) string {
	var b strings.Builder
	for i := 0; i < len(s); i++ {
		if s[i] == '\\' && i+1 < len(s) {
			i++
			switch s[i] {
			case 't':
				b.WriteByte('\t')
			case 'n':
				b.WriteByte('\n')
			default:
				b.WriteByte(s[i])
			}
			continue
		}
		b.WriteByte(s[i])
	}
	return b.String()
}

func (c fsConfig) readIndex() []trashItem {
	raw, err := os.ReadFile(filepath.Join(c.trashRoot(), trashIndex))
	if err != nil {
		return nil
	}
	var items []trashItem
	for _, line := range strings.Split(string(raw), "\n") {
		f := strings.Split(line, "\t")
		if len(f) != 5 {
			continue
		}
		at, _ := strconv.ParseInt(f[3], 10, 64)
		items = append(items, trashItem{ID: f[0], Name: unescapeField(f[1]), Original: unescapeField(f[2]), Deleted: at, Dir: f[4] == "1"})
	}
	return items
}

func (c fsConfig) writeIndex(items []trashItem) error {
	var b strings.Builder
	for _, it := range items {
		dir := "0"
		if it.Dir {
			dir = "1"
		}
		fmt.Fprintf(&b, "%s\t%s\t%s\t%d\t%s\n", it.ID, escapeField(it.Name), escapeField(it.Original), it.Deleted, dir)
	}
	tmp := filepath.Join(c.trashRoot(), trashIndex+".new")
	if err := os.WriteFile(tmp, []byte(b.String()), 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, filepath.Join(c.trashRoot(), trashIndex))
}

// trash moves a file or folder into the Trash folder, remembering where it came from.
func (c fsConfig) trash(path string) (map[string]any, *fsFailure) {
	full, bad := c.resolve(path)
	if bad != nil {
		return nil, bad
	}
	if c.protected(full) {
		return nil, &fsFailure{"protected", "This place cannot be deleted"}
	}
	if inside(full, c.trashRoot()) {
		return nil, &fsFailure{"intrash", "This is already in the Trash"}
	}
	st, err := os.Lstat(full)
	if err != nil {
		return nil, failure(err)
	}
	if err := os.MkdirAll(c.trashRoot(), 0o700); err != nil {
		return nil, failure(err)
	}
	now := time.Now().UnixMilli()
	id := strconv.FormatInt(now, 36) + "-" + strconv.FormatInt(int64(os.Getpid()), 36) + "-" + strconv.Itoa(len(c.readIndex()))
	stored := filepath.Join(c.trashRoot(), id)
	if err := os.Rename(full, stored); err != nil {
		if !errors.Is(err, syscall.EXDEV) {
			return nil, failure(err)
		}
		if err := copyTree(full, stored); err != nil {
			os.RemoveAll(stored)
			return nil, failure(err)
		}
		if err := os.RemoveAll(full); err != nil {
			return nil, failure(err)
		}
	}
	item := trashItem{ID: id, Name: filepath.Base(full), Original: full, Deleted: now, Dir: st.IsDir()}
	if err := c.writeIndex(append(c.readIndex(), item)); err != nil {
		return nil, failure(err)
	}
	return map[string]any{"path": full, "item": item}, nil
}

func (c fsConfig) trashList() map[string]any {
	items := c.readIndex()
	live := items[:0]
	for _, it := range items {
		if _, err := os.Lstat(filepath.Join(c.trashRoot(), it.ID)); err == nil {
			live = append(live, it)
		}
	}
	sort.SliceStable(live, func(i, j int) bool { return live[i].Deleted > live[j].Deleted })
	if live == nil {
		live = []trashItem{}
	}
	return map[string]any{"items": live, "root": c.trashRoot()}
}

func (c fsConfig) findItem(id string) (trashItem, []trashItem, *fsFailure) {
	items := c.readIndex()
	for _, it := range items {
		if it.ID == id {
			return it, items, nil
		}
	}
	return trashItem{}, items, &fsFailure{"missing", "This is not in the Trash"}
}

func without(items []trashItem, id string) []trashItem {
	out := make([]trashItem, 0, len(items))
	for _, it := range items {
		if it.ID != id {
			out = append(out, it)
		}
	}
	return out
}

// restore puts a trashed item back where it was, or in dest when one is given. The folder it goes to is made if it is gone.
func (c fsConfig) restore(id, dest string, how clash) (map[string]any, *fsFailure) {
	it, items, bad := c.findItem(id)
	if bad != nil {
		return nil, bad
	}
	stored := filepath.Join(c.trashRoot(), it.ID)
	if _, err := os.Lstat(stored); err != nil {
		return nil, failure(err)
	}
	to := it.Original
	if dest != "" {
		d, bad := c.resolve(dest)
		if bad != nil {
			return nil, bad
		}
		to = filepath.Join(d, it.Name)
	}
	if err := os.MkdirAll(filepath.Dir(to), 0o755); err != nil {
		return nil, failure(err)
	}
	final, bad := c.target(to, how, "")
	if bad != nil {
		return nil, bad
	}
	if err := os.Rename(stored, final); err != nil {
		if !errors.Is(err, syscall.EXDEV) {
			return nil, failure(err)
		}
		if err := copyTree(stored, final); err != nil {
			os.RemoveAll(final)
			return nil, failure(err)
		}
		os.RemoveAll(stored)
	}
	if err := c.writeIndex(without(items, id)); err != nil {
		return nil, failure(err)
	}
	return map[string]any{"path": final}, nil
}

// trashDelete removes one item from the Trash for good; with an empty id it empties the Trash and says how many went.
func (c fsConfig) trashDelete(id string) (map[string]any, *fsFailure) {
	if id == "" {
		items := c.readIndex()
		count := 0
		for _, it := range items {
			if err := os.RemoveAll(filepath.Join(c.trashRoot(), it.ID)); err == nil {
				count++
			}
		}
		if err := c.writeIndex(nil); err != nil && len(items) > 0 {
			return nil, failure(err)
		}
		return map[string]any{"count": count}, nil
	}
	_, items, bad := c.findItem(id)
	if bad != nil {
		return nil, bad
	}
	if err := os.RemoveAll(filepath.Join(c.trashRoot(), id)); err != nil {
		return nil, failure(err)
	}
	if err := c.writeIndex(without(items, id)); err != nil {
		return nil, failure(err)
	}
	return map[string]any{"count": 1}, nil
}

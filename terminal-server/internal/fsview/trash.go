package fsview

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"syscall"
	"time"

	"whatcode/terminal-server/internal/wire"
)

// The Trash: what is deleted from the file view goes to a folder in Termux's home, with an index that remembers where
// each item came from, until it is restored or deleted for good.

const (
	trashFolder = ".WhatCodeTrash"
	trashIndex  = "trash_index.tsv"
)

type trashItem struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	Original string `json:"original"`
	Deleted  int64  `json:"deleted"`
	Dir      bool   `json:"dir"`
}

func (c Config) trashRoot() string { return filepath.Join(c.home, trashFolder) }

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

func (c Config) readIndex() []trashItem {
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

func (c Config) writeIndex(items []trashItem) error {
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
func (c Config) trash(path string) (map[string]any, *wire.Failure) {
	full, bad := c.Resolve(path)
	if bad != nil {
		return nil, bad
	}
	if c.protected(full) {
		return nil, wire.Fail("protected", "This place cannot be deleted")
	}
	if inside(full, c.trashRoot()) {
		return nil, wire.Fail("intrash", "This is already in the Trash")
	}
	st, err := os.Lstat(full)
	if err != nil {
		return nil, wire.Failed(err)
	}
	if err := os.MkdirAll(c.trashRoot(), 0o700); err != nil {
		return nil, wire.Failed(err)
	}
	now := time.Now().UnixMilli()
	id := strconv.FormatInt(now, 36) + "-" + strconv.FormatInt(int64(os.Getpid()), 36) + "-" + strconv.Itoa(len(c.readIndex()))
	stored := filepath.Join(c.trashRoot(), id)
	if err := os.Rename(full, stored); err != nil {
		if !errors.Is(err, syscall.EXDEV) {
			return nil, wire.Failed(err)
		}
		if err := copyTree(full, stored); err != nil {
			os.RemoveAll(stored)
			return nil, wire.Failed(err)
		}
		if err := os.RemoveAll(full); err != nil {
			return nil, wire.Failed(err)
		}
	}
	item := trashItem{ID: id, Name: filepath.Base(full), Original: full, Deleted: now, Dir: st.IsDir()}
	if err := c.writeIndex(append(c.readIndex(), item)); err != nil {
		return nil, wire.Failed(err)
	}
	return map[string]any{"path": full, "item": item}, nil
}

func (c Config) trashList() map[string]any {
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

func (c Config) findItem(id string) (trashItem, []trashItem, *wire.Failure) {
	items := c.readIndex()
	for _, it := range items {
		if it.ID == id {
			return it, items, nil
		}
	}
	return trashItem{}, items, wire.Fail("missing", "This is not in the Trash")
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
func (c Config) restore(id, dest string, how clash) (map[string]any, *wire.Failure) {
	it, items, bad := c.findItem(id)
	if bad != nil {
		return nil, bad
	}
	stored := filepath.Join(c.trashRoot(), it.ID)
	if _, err := os.Lstat(stored); err != nil {
		return nil, wire.Failed(err)
	}
	to := it.Original
	if dest != "" {
		d, bad := c.Resolve(dest)
		if bad != nil {
			return nil, bad
		}
		to = filepath.Join(d, it.Name)
	}
	if err := os.MkdirAll(filepath.Dir(to), 0o755); err != nil {
		return nil, wire.Failed(err)
	}
	final, bad := c.target(to, how, "")
	if bad != nil {
		return nil, bad
	}
	if err := os.Rename(stored, final); err != nil {
		if !errors.Is(err, syscall.EXDEV) {
			return nil, wire.Failed(err)
		}
		if err := copyTree(stored, final); err != nil {
			os.RemoveAll(final)
			return nil, wire.Failed(err)
		}
		os.RemoveAll(stored)
	}
	if err := c.writeIndex(without(items, id)); err != nil {
		return nil, wire.Failed(err)
	}
	return map[string]any{"path": final}, nil
}

// trashDelete removes one item from the Trash for good; with an empty id it empties the Trash and says how many went.
func (c Config) trashDelete(id string) (map[string]any, *wire.Failure) {
	if id == "" {
		items := c.readIndex()
		count := 0
		for _, it := range items {
			if err := os.RemoveAll(filepath.Join(c.trashRoot(), it.ID)); err == nil {
				count++
			}
		}
		if err := c.writeIndex(nil); err != nil && len(items) > 0 {
			return nil, wire.Failed(err)
		}
		return map[string]any{"count": count}, nil
	}
	_, items, bad := c.findItem(id)
	if bad != nil {
		return nil, bad
	}
	if err := os.RemoveAll(filepath.Join(c.trashRoot(), id)); err != nil {
		return nil, wire.Failed(err)
	}
	if err := c.writeIndex(without(items, id)); err != nil {
		return nil, wire.Failed(err)
	}
	return map[string]any{"count": 1}, nil
}

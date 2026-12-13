package fsview

import (
	"encoding/base64"
	"encoding/json"
	"os"
	"path/filepath"
	"testing"

	"whatcode/terminal-server/internal/wire"
)

func editConfig(t *testing.T) (Config, string) {
	t.Helper()
	root := t.TempDir()
	c := Config{home: filepath.Join(root, "home"), prefix: filepath.Join(root, "usr"), tmp: filepath.Join(root, "usr", "tmp")}
	for _, d := range []string{c.home, c.prefix, c.tmp} {
		if err := os.MkdirAll(d, 0o755); err != nil {
			t.Fatal(err)
		}
	}
	return c, c.home
}

func b64(s string) string { return base64.StdEncoding.EncodeToString([]byte(s)) }

func mustWrite(t *testing.T, p, text string, mode os.FileMode) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(p, []byte(text), mode); err != nil {
		t.Fatal(err)
	}
	if err := os.Chmod(p, mode); err != nil {
		t.Fatal(err)
	}
}

func readText(t *testing.T, p string) string {
	t.Helper()
	b, err := os.ReadFile(p)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func wantCode(t *testing.T, bad *wire.Failure, code string) {
	t.Helper()
	if bad == nil {
		t.Fatalf("wanted the failure %q, got none", code)
	}
	if bad.Code != code {
		t.Fatalf("wanted the failure %q, got %q (%s)", code, bad.Code, bad.Msg)
	}
}

func wantNone(t *testing.T, bad *wire.Failure) {
	t.Helper()
	if bad != nil {
		t.Fatalf("unexpected failure %q: %s", bad.Code, bad.Msg)
	}
}

func exists(p string) bool { _, err := os.Lstat(p); return err == nil }

// ------------------------------------------------------------------ writing

func TestWriteMakesAndFillsAFileInPieces(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "a.txt")
	_, bad := c.write(fsRequest{Path: p, Data: b64("hello "), Truncate: true})
	wantNone(t, bad)
	_, bad = c.write(fsRequest{Path: p, Data: b64("world"), Offset: 6})
	wantNone(t, bad)
	if got := readText(t, p); got != "hello world" {
		t.Fatalf("got %q", got)
	}
	// Writing again from the start with truncate cuts what was there.
	_, bad = c.write(fsRequest{Path: p, Data: b64("hi"), Truncate: true})
	wantNone(t, bad)
	if got := readText(t, p); got != "hi" {
		t.Fatalf("got %q", got)
	}
}

func TestSaveInPiecesOnlyReplacesTheFileAtTheCommit(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "run.sh")
	mustWrite(t, p, "old", 0o755)
	_, bad := c.write(fsRequest{Path: p, Data: b64("new "), Upload: "u1"})
	wantNone(t, bad)
	if got := readText(t, p); got != "old" {
		t.Fatalf("the real file changed before the commit: %q", got)
	}
	out, bad := c.write(fsRequest{Path: p, Data: b64("text"), Offset: 4, Upload: "u1", Commit: true})
	wantNone(t, bad)
	if got := readText(t, p); got != "new text" {
		t.Fatalf("got %q", got)
	}
	if exists(partPath(p, "u1")) {
		t.Fatal("the part file is still there")
	}
	st, _ := os.Stat(p)
	if st.Mode().Perm() != 0o755 {
		t.Fatalf("permissions lost: %v", st.Mode().Perm())
	}
	if out["size"].(int64) != 8 || out["modified"].(int64) != st.ModTime().UnixMilli() {
		t.Fatalf("answer does not describe the new file: %v", out)
	}
}

func TestSaveFailsWhenTheFileChangedAfterItWasOpened(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "a.txt")
	mustWrite(t, p, "mine", 0o644)
	st, _ := os.Stat(p)
	opened := st.ModTime().UnixMilli()
	// Someone else saves it in the meantime.
	if err := os.Chtimes(p, st.ModTime().Add(5e9), st.ModTime().Add(5e9)); err != nil {
		t.Fatal(err)
	}
	_, bad := c.write(fsRequest{Path: p, Data: b64("theirs"), Upload: "u2", Commit: true, Expect: opened})
	wantCode(t, bad, "changed")
	if got := readText(t, p); got != "mine" {
		t.Fatalf("the file was overwritten: %q", got)
	}
	if exists(partPath(p, "u2")) {
		t.Fatal("the part file was left behind")
	}
}

func TestSaveWithoutACheckOverwrites(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "a.txt")
	mustWrite(t, p, "mine", 0o644)
	_, bad := c.write(fsRequest{Path: p, Data: b64("forced"), Upload: "u3", Commit: true})
	wantNone(t, bad)
	if got := readText(t, p); got != "forced" {
		t.Fatalf("got %q", got)
	}
}

func TestAbortRemovesThePartFile(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "a.txt")
	_, bad := c.write(fsRequest{Path: p, Data: b64("half"), Upload: "u4"})
	wantNone(t, bad)
	if !exists(partPath(p, "u4")) {
		t.Fatal("no part file")
	}
	_, bad = c.abort(p, "u4")
	wantNone(t, bad)
	if exists(partPath(p, "u4")) || exists(p) {
		t.Fatal("abort left something")
	}
}

func TestWriteRefusesBadInput(t *testing.T) {
	c, home := editConfig(t)
	_, bad := c.write(fsRequest{Path: filepath.Join(home, "a"), Data: "!!not base64"})
	wantCode(t, bad, "bad")
	_, bad = c.write(fsRequest{Path: filepath.Join(home, "a"), Data: b64("x"), Upload: "../evil"})
	wantCode(t, bad, "bad")
	_, bad = c.write(fsRequest{Path: filepath.Join(home, "a"), Data: b64("x"), Offset: -1})
	wantCode(t, bad, "bad")
	_, bad = c.write(fsRequest{Path: home, Data: b64("x")})
	wantCode(t, bad, "isdir")
	_, bad = c.write(fsRequest{Path: "relative/path", Data: b64("x")})
	wantCode(t, bad, "bad")
}

// ------------------------------------------------------------------ making things

func TestCreateFileAndFolder(t *testing.T) {
	c, home := editConfig(t)
	_, bad := c.create(filepath.Join(home, "new.txt"), false)
	wantNone(t, bad)
	_, bad = c.create(filepath.Join(home, "new.txt"), false)
	wantCode(t, bad, "exists")
	_, bad = c.create(filepath.Join(home, "a", "b", "c"), true)
	wantNone(t, bad)
	if st, err := os.Stat(filepath.Join(home, "a", "b", "c")); err != nil || !st.IsDir() {
		t.Fatal("the folders were not made")
	}
	_, bad = c.create(filepath.Join(home, "a"), true)
	wantCode(t, bad, "exists")
	_, bad = c.create(filepath.Join(home, "nope", "file.txt"), false)
	wantCode(t, bad, "missing")
}

// ------------------------------------------------------------------ moving and copying

func TestMoveAndTheThreeWaysOfClashing(t *testing.T) {
	c, home := editConfig(t)
	a, b := filepath.Join(home, "a.txt"), filepath.Join(home, "b.txt")
	mustWrite(t, a, "A", 0o644)
	mustWrite(t, b, "B", 0o644)

	_, bad := c.move(a, b, clashFail)
	wantCode(t, bad, "exists")
	if readText(t, a) != "A" || readText(t, b) != "B" {
		t.Fatal("a failed move changed something")
	}

	out, bad := c.move(a, b, clashKeepBoth)
	wantNone(t, bad)
	if out["path"] != filepath.Join(home, "b (1).txt") || readText(t, filepath.Join(home, "b (1).txt")) != "A" || readText(t, b) != "B" {
		t.Fatalf("keep both went wrong: %v", out)
	}
	if exists(a) {
		t.Fatal("the source is still there")
	}

	mustWrite(t, a, "A2", 0o644)
	_, bad = c.move(a, b, clashReplace)
	wantNone(t, bad)
	if readText(t, b) != "A2" || exists(a) {
		t.Fatal("replace went wrong")
	}
}

func TestMoveRefusesAFolderIntoItselfAndProtectedPlaces(t *testing.T) {
	c, home := editConfig(t)
	d := filepath.Join(home, "d")
	mustWrite(t, filepath.Join(d, "f"), "x", 0o644)
	_, bad := c.move(d, filepath.Join(d, "sub"), clashFail)
	wantCode(t, bad, "inside")
	_, bad = c.move(home, filepath.Join(c.prefix, "tmp", "home"), clashFail)
	wantCode(t, bad, "protected")
	_, bad = c.move(filepath.Join(home, "missing"), filepath.Join(home, "x"), clashFail)
	wantCode(t, bad, "missing")
}

func TestCopyFolderKeepsPermissionsAndLinks(t *testing.T) {
	c, home := editConfig(t)
	src := filepath.Join(home, "proj")
	mustWrite(t, filepath.Join(src, "run.sh"), "#!/bin/sh", 0o755)
	mustWrite(t, filepath.Join(src, "sub", "n.txt"), "note", 0o600)
	if err := os.Symlink("sub/n.txt", filepath.Join(src, "link")); err != nil {
		t.Fatal(err)
	}
	dst := filepath.Join(home, "proj2")
	out, bad := c.copy(src, dst, clashFail)
	wantNone(t, bad)
	if out["path"] != dst {
		t.Fatalf("path %v", out["path"])
	}
	if st, _ := os.Stat(filepath.Join(dst, "run.sh")); st.Mode().Perm() != 0o755 {
		t.Fatalf("mode %v", st.Mode().Perm())
	}
	if st, _ := os.Stat(filepath.Join(dst, "sub", "n.txt")); st.Mode().Perm() != 0o600 || readText(t, filepath.Join(dst, "sub", "n.txt")) != "note" {
		t.Fatal("nested file wrong")
	}
	if to, err := os.Readlink(filepath.Join(dst, "link")); err != nil || to != "sub/n.txt" {
		t.Fatalf("link not kept: %q %v", to, err)
	}
	if !exists(src) {
		t.Fatal("the original is gone")
	}
}

func TestCopyOntoItselfMakesASecondCopyAndNeverIntoItself(t *testing.T) {
	c, home := editConfig(t)
	a := filepath.Join(home, "a.txt")
	mustWrite(t, a, "A", 0o644)
	out, bad := c.copy(a, a, clashReplace)
	wantNone(t, bad)
	if out["path"] != filepath.Join(home, "a (1).txt") {
		t.Fatalf("got %v", out["path"])
	}
	d := filepath.Join(home, "d")
	mustWrite(t, filepath.Join(d, "f"), "x", 0o644)
	_, bad = c.copy(d, filepath.Join(d, "inner"), clashFail)
	wantCode(t, bad, "inside")
	if exists(filepath.Join(d, "inner")) {
		t.Fatal("a copy into itself was started")
	}
}

func TestFreeNameCountsUp(t *testing.T) {
	dir := t.TempDir()
	mustWrite(t, filepath.Join(dir, "x.tar.gz"), "", 0o644)
	if got := freeName(dir, "x.tar.gz"); got != "x.tar (1).gz" {
		t.Fatalf("got %q", got)
	}
	mustWrite(t, filepath.Join(dir, "x.tar (1).gz"), "", 0o644)
	if got := freeName(dir, "x.tar.gz"); got != "x.tar (2).gz" {
		t.Fatalf("got %q", got)
	}
	mustWrite(t, filepath.Join(dir, ".bashrc"), "", 0o644)
	if got := freeName(dir, ".bashrc"); got != ".bashrc (1)" {
		t.Fatalf("got %q", got)
	}
}

// ------------------------------------------------------------------ deleting and permissions

func TestDeleteRemovesFoldersAndRefusesProtectedPlaces(t *testing.T) {
	c, home := editConfig(t)
	d := filepath.Join(home, "d")
	mustWrite(t, filepath.Join(d, "x", "y"), "1", 0o644)
	_, bad := c.remove(d)
	wantNone(t, bad)
	if exists(d) {
		t.Fatal("not deleted")
	}
	for _, p := range []string{"/", home, c.prefix} {
		_, bad = c.remove(p)
		wantCode(t, bad, "protected")
	}
	_, bad = c.remove(filepath.Join(home, "missing"))
	wantCode(t, bad, "missing")
}

func TestDeleteOfALinkLeavesItsTarget(t *testing.T) {
	c, home := editConfig(t)
	target := filepath.Join(home, "real")
	mustWrite(t, filepath.Join(target, "f"), "keep", 0o644)
	link := filepath.Join(home, "ln")
	if err := os.Symlink(target, link); err != nil {
		t.Fatal(err)
	}
	_, bad := c.remove(link)
	wantNone(t, bad)
	if exists(link) || readText(t, filepath.Join(target, "f")) != "keep" {
		t.Fatal("deleting the link touched what it points to")
	}
}

func TestChmod(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "a.sh")
	mustWrite(t, p, "x", 0o644)
	_, bad := c.chmod(p, "755")
	wantNone(t, bad)
	if st, _ := os.Stat(p); st.Mode().Perm() != 0o755 {
		t.Fatalf("mode %v", st.Mode().Perm())
	}
	_, bad = c.chmod(p, "9z")
	wantCode(t, bad, "bad")
	_, bad = c.chmod(p, "77777")
	wantCode(t, bad, "bad")
}

// ------------------------------------------------------------------ the Trash

func TestTrashAndRestore(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "proj", "notes.txt")
	mustWrite(t, p, "keep me", 0o644)
	out, bad := c.trash(p)
	wantNone(t, bad)
	if exists(p) {
		t.Fatal("still in place")
	}
	item := out["item"].(trashItem)
	if item.Name != "notes.txt" || item.Original != p || item.Dir {
		t.Fatalf("item %+v", item)
	}
	list := c.trashList()["items"].([]trashItem)
	if len(list) != 1 || list[0].ID != item.ID {
		t.Fatalf("list %+v", list)
	}
	back, bad := c.restore(item.ID, "", clashFail)
	wantNone(t, bad)
	if back["path"] != p || readText(t, p) != "keep me" {
		t.Fatalf("restore went wrong: %v", back)
	}
	if n := len(c.trashList()["items"].([]trashItem)); n != 0 {
		t.Fatalf("%d left in the Trash", n)
	}
}

func TestRestoreRebuildsAMissingFolderAndHandlesAClash(t *testing.T) {
	c, home := editConfig(t)
	d := filepath.Join(home, "gone", "deep")
	p := filepath.Join(d, "f.txt")
	mustWrite(t, p, "one", 0o644)
	out, _ := c.trash(filepath.Join(home, "gone"))
	item := out["item"].(trashItem)
	if !item.Dir {
		t.Fatal("a folder was not marked as one")
	}
	_, bad := c.restore(item.ID, "", clashFail)
	wantNone(t, bad)
	if readText(t, p) != "one" {
		t.Fatal("the folder did not come back whole")
	}
	// Trash it again, and put another thing where it was: restoring now clashes.
	out, _ = c.trash(filepath.Join(home, "gone"))
	item = out["item"].(trashItem)
	mustWrite(t, filepath.Join(home, "gone", "other"), "x", 0o644)
	_, bad = c.restore(item.ID, "", clashFail)
	wantCode(t, bad, "exists")
	if len(c.trashList()["items"].([]trashItem)) != 1 {
		t.Fatal("a failed restore must leave the item in the Trash")
	}
	back, bad := c.restore(item.ID, "", clashKeepBoth)
	wantNone(t, bad)
	if back["path"] != filepath.Join(home, "gone (1)") {
		t.Fatalf("got %v", back["path"])
	}
}

func TestRestoreToAnotherFolder(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "a.txt")
	mustWrite(t, p, "A", 0o644)
	out, _ := c.trash(p)
	item := out["item"].(trashItem)
	elsewhere := filepath.Join(home, "elsewhere")
	if err := os.MkdirAll(elsewhere, 0o755); err != nil {
		t.Fatal(err)
	}
	back, bad := c.restore(item.ID, elsewhere, clashFail)
	wantNone(t, bad)
	if back["path"] != filepath.Join(elsewhere, "a.txt") {
		t.Fatalf("got %v", back["path"])
	}
}

func TestTrashDeleteOneAndEmpty(t *testing.T) {
	c, home := editConfig(t)
	var ids []string
	for _, n := range []string{"a", "b", "c"} {
		p := filepath.Join(home, n)
		mustWrite(t, p, n, 0o644)
		out, bad := c.trash(p)
		wantNone(t, bad)
		ids = append(ids, out["item"].(trashItem).ID)
	}
	if len(ids) != 3 || ids[0] == ids[1] || ids[1] == ids[2] {
		t.Fatalf("ids must differ: %v", ids)
	}
	_, bad := c.trashDelete(ids[0])
	wantNone(t, bad)
	if exists(filepath.Join(c.trashRoot(), ids[0])) || len(c.trashList()["items"].([]trashItem)) != 2 {
		t.Fatal("the item was not removed")
	}
	out, bad := c.trashDelete("")
	wantNone(t, bad)
	if out["count"].(int) != 2 || len(c.trashList()["items"].([]trashItem)) != 0 {
		t.Fatalf("emptying went wrong: %v", out)
	}
	_, bad = c.trashDelete("nope")
	wantCode(t, bad, "missing")
}

func TestTrashRefusesItsOwnFolderAndProtectedPlaces(t *testing.T) {
	c, home := editConfig(t)
	mustWrite(t, filepath.Join(home, "a"), "a", 0o644)
	out, _ := c.trash(filepath.Join(home, "a"))
	stored := filepath.Join(c.trashRoot(), out["item"].(trashItem).ID)
	_, bad := c.trash(stored)
	wantCode(t, bad, "intrash")
	_, bad = c.trash(c.trashRoot())
	wantCode(t, bad, "protected")
	_, bad = c.trash(home)
	wantCode(t, bad, "protected")
}

func TestTrashIndexSurvivesStrangeNames(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "tab\there\nand\\slash.txt")
	mustWrite(t, p, "x", 0o644)
	out, bad := c.trash(p)
	wantNone(t, bad)
	item := out["item"].(trashItem)
	got := c.trashList()["items"].([]trashItem)
	if len(got) != 1 || got[0].Name != item.Name || got[0].Original != p {
		t.Fatalf("index mangled the name: %+v", got)
	}
}

// ------------------------------------------------------------------ over the wire

func TestEditRequestsThroughTheJSONInterface(t *testing.T) {
	c, home := editConfig(t)
	p := filepath.Join(home, "x.txt")
	ask := func(req map[string]any) map[string]any {
		raw, _ := json.Marshal(req)
		var out map[string]any
		if err := json.Unmarshal(c.answer(raw), &out); err != nil {
			t.Fatal(err)
		}
		return out
	}
	if out := ask(map[string]any{"id": 1, "op": "write", "path": p, "data": b64("hello"), "truncate": true}); out["ok"] != true {
		t.Fatalf("write: %v", out)
	}
	if out := ask(map[string]any{"id": 2, "op": "create", "path": filepath.Join(home, "d"), "dir": true}); out["ok"] != true {
		t.Fatalf("create: %v", out)
	}
	if out := ask(map[string]any{"id": 3, "op": "move", "path": p, "dest": filepath.Join(home, "d", "x.txt")}); out["ok"] != true {
		t.Fatalf("move: %v", out)
	}
	out := ask(map[string]any{"id": 4, "op": "trash", "path": filepath.Join(home, "d")})
	if out["ok"] != true {
		t.Fatalf("trash: %v", out)
	}
	item := out["item"].(map[string]any)
	if item["name"] != "d" || item["dir"] != true {
		t.Fatalf("item %v", item)
	}
	if out := ask(map[string]any{"id": 5, "op": "restore", "item": item["id"], "clash": "fail"}); out["ok"] != true {
		t.Fatalf("restore: %v", out)
	}
	if got := readText(t, filepath.Join(home, "d", "x.txt")); got != "hello" {
		t.Fatalf("got %q", got)
	}
	bad := ask(map[string]any{"id": 6, "op": "delete", "path": home})
	if bad["ok"] != false || bad["code"] != "protected" {
		t.Fatalf("deleting home must be refused: %v", bad)
	}
}

func TestSavingThroughALinkChangesTheFileAndKeepsTheLink(t *testing.T) {
	c, home := editConfig(t)
	// The temporary folder may itself be reached through a link, so compare with the real one.
	home, err := filepath.EvalSymlinks(home)
	if err != nil {
		t.Fatal(err)
	}
	real := filepath.Join(home, "dots", "rc")
	link := filepath.Join(home, ".rc")
	mustWrite(t, real, "old", 0o600)
	if err := os.Symlink(real, link); err != nil {
		t.Fatal(err)
	}
	opened, bad := c.read(link, 0, 0)
	wantNone(t, bad)
	_, bad = c.write(fsRequest{Path: link, Data: b64("new"), Upload: "t1", Commit: true, Expect: opened["modified"].(int64)})
	wantNone(t, bad)
	st, err := os.Lstat(link)
	if err != nil || st.Mode()&os.ModeSymlink == 0 {
		t.Fatal("the link is no longer a link")
	}
	if got := readText(t, real); got != "new" {
		t.Fatalf("the file holds %q", got)
	}
}

func TestReplacingAFolderWithSomethingInsideItIsRefused(t *testing.T) {
	c, home := editConfig(t)
	deep := filepath.Join(home, "x", "a", "a")
	mustWrite(t, deep, "keep", 0o600)
	_, bad := c.move(deep, filepath.Join(home, "x", "a"), clashReplace)
	wantCode(t, bad, "inside")
	_, bad = c.copy(deep, filepath.Join(home, "x", "a"), clashReplace)
	wantCode(t, bad, "inside")
	if got := readText(t, deep); got != "keep" {
		t.Fatalf("the file holds %q", got)
	}
}

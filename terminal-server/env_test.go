package main

import (
	"strings"
	"testing"
)

func TestEnvSetsTheTerminalAndFillsGaps(t *testing.T) {
	env := buildEnv([]string{"FOO=bar", "WCTERM_TOKEN=secret", "TERM=dumb"})
	want := map[string]string{
		"TERM": "xterm-256color", "COLORTERM": "truecolor", "FOO": "bar",
		"PREFIX": defaultPrefix, "HOME": defaultHome, "PATH": defaultPrefix + "/bin", "LANG": "en_US.UTF-8",
	}
	for k, v := range want {
		if got := envValue(env, k); got != v {
			t.Errorf("%s = %q, want %q", k, got, v)
		}
	}
	for _, kv := range env {
		if strings.HasPrefix(kv, "WCTERM_TOKEN=") {
			t.Error("the token must not reach the shell")
		}
	}
}

func TestEnvKeepsWhatTermuxSet(t *testing.T) {
	env := buildEnv([]string{"PREFIX=/p", "HOME=/h", "PATH=/a:/b", "LANG=de_DE.UTF-8"})
	for k, v := range map[string]string{"PREFIX": "/p", "HOME": "/h", "PATH": "/a:/b", "LANG": "de_DE.UTF-8"} {
		if got := envValue(env, k); got != v {
			t.Errorf("%s = %q, want %q", k, got, v)
		}
	}
}

func TestResolveDirFallsBackToHome(t *testing.T) {
	env := []string{"HOME=" + t.TempDir()}
	if got := resolveDir("/no/such/folder", env); got != envValue(env, "HOME") {
		t.Fatal(got)
	}
	d := t.TempDir()
	if got := resolveDir(d, env); got != d {
		t.Fatal(got)
	}
}

func TestResolveShellIgnoresAMissingOne(t *testing.T) {
	got := resolveShell("/no/such/shell", buildEnv(nil))
	if !isExecutableFile(got) {
		t.Fatalf("%q is not a program", got)
	}
}

package shell

import (
	"strings"
	"testing"
)

func TestEnvSetsTheTerminalAndFillsGaps(t *testing.T) {
	env := BuildEnv([]string{"FOO=bar", "WCTERM_TOKEN=secret", "TERM=dumb"})
	want := map[string]string{
		"TERM": "xterm-256color", "COLORTERM": "truecolor", "FOO": "bar",
		"PREFIX": defaultPrefix, "HOME": defaultHome, "PATH": defaultPrefix + "/bin", "LANG": "en_US.UTF-8",
	}
	for k, v := range want {
		if got := EnvValue(env, k); got != v {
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
	env := BuildEnv([]string{"PREFIX=/p", "HOME=/h", "PATH=/a:/b", "LANG=de_DE.UTF-8"})
	for k, v := range map[string]string{"PREFIX": "/p", "HOME": "/h", "PATH": "/a:/b", "LANG": "de_DE.UTF-8"} {
		if got := EnvValue(env, k); got != v {
			t.Errorf("%s = %q, want %q", k, got, v)
		}
	}
}

func TestResolveDirFallsBackToHome(t *testing.T) {
	env := []string{"HOME=" + t.TempDir()}
	if got := resolveDir("/no/such/folder", env); got != EnvValue(env, "HOME") {
		t.Fatal(got)
	}
	d := t.TempDir()
	if got := resolveDir(d, env); got != d {
		t.Fatal(got)
	}
}

func TestResolveShellIgnoresAMissingOne(t *testing.T) {
	got := resolveShell("/no/such/shell", BuildEnv(nil))
	if !IsExecutableFile(got) {
		t.Fatalf("%q is not a program", got)
	}
}

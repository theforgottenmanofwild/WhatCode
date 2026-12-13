// Package shell runs the shells of the terminal tabs: the environment a shell starts in, the pseudo terminal it runs
// on, the sessions that keep its output for a client that comes back, and the manager that holds the sessions.
package shell

import (
	"os"
	"os/exec"
	"sort"
	"strings"
)

const (
	defaultPrefix = "/data/data/com.termux/files/usr"
	defaultHome   = "/data/data/com.termux/files/home"
)

// BuildEnv is the environment of a new shell: what the server itself runs with (Termux started it, so that is
// Termux's), with the terminal type set and HOME, PREFIX, PATH and LANG filled in when they are missing.
func BuildEnv(base []string) []string {
	m := map[string]string{}
	for _, kv := range base {
		if i := strings.IndexByte(kv, '='); i > 0 {
			m[kv[:i]] = kv[i+1:]
		}
	}
	delete(m, "WCTERM_TOKEN")
	prefix := m["PREFIX"]
	if prefix == "" {
		prefix = defaultPrefix
	}
	m["PREFIX"] = prefix
	if m["HOME"] == "" {
		m["HOME"] = defaultHome
	}
	if m["PATH"] == "" {
		m["PATH"] = prefix + "/bin"
	}
	if m["LANG"] == "" {
		m["LANG"] = "en_US.UTF-8"
	}
	m["TERM"] = "xterm-256color"
	m["COLORTERM"] = "truecolor"
	out := make([]string, 0, len(m))
	for k, v := range m {
		out = append(out, k+"="+v)
	}
	sort.Strings(out)
	return out
}

// EnvValue is the value of key in an environment list, or "".
func EnvValue(env []string, key string) string {
	for _, kv := range env {
		if strings.HasPrefix(kv, key+"=") {
			return kv[len(key)+1:]
		}
	}
	return ""
}

// IsExecutableFile says whether path is a regular file that can be run.
func IsExecutableFile(path string) bool {
	st, err := os.Stat(path)
	return err == nil && st.Mode().IsRegular() && st.Mode()&0o111 != 0
}

// resolveShell is the shell to run: the one asked for if it is a real program, else Termux's bash, sh, or whatever
// sh the system has.
func resolveShell(asked string, env []string) string {
	if strings.HasPrefix(asked, "/") && IsExecutableFile(asked) {
		return asked
	}
	prefix := EnvValue(env, "PREFIX")
	for _, p := range []string{prefix + "/bin/bash", prefix + "/bin/sh", "/system/bin/sh", "/bin/sh"} {
		if IsExecutableFile(p) {
			return p
		}
	}
	if p, err := exec.LookPath("sh"); err == nil {
		return p
	}
	return "/bin/sh"
}

// resolveDir is where a new shell starts: the folder asked for if it exists, else home.
func resolveDir(asked string, env []string) string {
	if asked != "" {
		if st, err := os.Stat(asked); err == nil && st.IsDir() {
			return asked
		}
	}
	home := EnvValue(env, "HOME")
	if st, err := os.Stat(home); err == nil && st.IsDir() {
		return home
	}
	return "/"
}

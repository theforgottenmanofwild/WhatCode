package gitview

import (
	"io"
	"os"
	"strings"
)

// Askpass is what git runs, as this same program with WCGIT_ASKPASS=1, when it needs a user name or a password.
func Askpass(w io.Writer, args []string) {
	prompt := strings.ToLower(strings.Join(args, " "))
	if strings.Contains(prompt, "username") {
		io.WriteString(w, os.Getenv("WCGIT_USER")+"\n")
		return
	}
	io.WriteString(w, os.Getenv("WCGIT_PASS")+"\n")
}

package gitview

import (
	"context"
	"errors"
	"os"
	"os/exec"
	"strconv"
	"time"

	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wire"
)

func findPkg(env []string) string {
	p := shell.EnvValue(env, "PREFIX") + "/bin/pkg"
	if shell.IsExecutableFile(p) {
		return p
	}
	return ""
}

// installGit runs `pkg install -y git` (with openssh too when ssh is asked for), sending what it prints as log
// messages. If that fails it updates the package lists and tries once more.
func (g *Git) installGit(ctx context.Context, id int64, ssh bool, send func([]byte) error) *wire.Failure {
	env := gitEnv(g.env, "")
	pkg := findPkg(env)
	if pkg == "" {
		return wire.Fail("nopkg", "Termux's package manager (pkg) was not found")
	}
	env = append(env, "DEBIAN_FRONTEND=noninteractive")
	ctx, cancel := context.WithTimeout(ctx, 20*time.Minute)
	defer cancel()
	log := func(text string) {
		_ = send(wire.MustJSON(map[string]any{"id": id, "type": "log", "text": text}))
	}
	install := []string{pkg, "install", "-y", "-o", "Dpkg::Options::=--force-confold", "git"}
	if ssh {
		install = append(install, "openssh")
	}
	runErr := runLogged(ctx, env, install, log)
	if runErr != nil && ctx.Err() == nil {
		log("\nThat did not work. Updating the package lists and trying again.\n")
		update := []string{pkg, "update", "-y"}
		if apt := shell.EnvValue(env, "PREFIX") + "/bin/apt-get"; shell.IsExecutableFile(apt) {
			update = []string{apt, "update"}
		}
		// A mirror that fails can make the update end badly although the lists that matter arrived.
		_ = runLogged(ctx, env, update, log)
		runErr = runLogged(ctx, env, install, log)
	}
	if runErr != nil {
		var ee *exec.ExitError
		if errors.As(runErr, &ee) {
			return wire.Fail("failed", "pkg ended with code "+strconv.Itoa(ee.ExitCode()))
		}
		return wire.Failed(runErr)
	}
	if findGit(env) == "" {
		return wire.Fail("nogit", "Git is still not found after installing")
	}
	return nil
}

// runLogged runs a command to its end, handing what it prints (both outputs, as it comes) to log.
func runLogged(ctx context.Context, env, argv []string, log func(string)) error {
	cmd := exec.CommandContext(ctx, argv[0], argv[1:]...)
	startGroup(ctx, cmd)
	cmd.Env = env
	pr, pw, err := os.Pipe()
	if err != nil {
		return err
	}
	cmd.Stdout = pw
	cmd.Stderr = pw
	if err := cmd.Start(); err != nil {
		pr.Close()
		pw.Close()
		return err
	}
	pw.Close()
	done := make(chan struct{})
	go func() {
		defer close(done)
		buf := make([]byte, 4096)
		for {
			n, err := pr.Read(buf)
			if n > 0 {
				log(string(buf[:n]))
			}
			if err != nil {
				return
			}
		}
	}()
	runErr := cmd.Wait()
	<-done
	pr.Close()
	return runErr
}

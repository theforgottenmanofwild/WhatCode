// wcterm is the small server WhatCode starts inside Termux. It listens on the loopback address only and gives the
// app one WebSocket per terminal tab, each a real pseudo terminal running Termux's shell.
package main

import (
	"flag"
	"fmt"
	"net"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"whatcode/terminal-server/internal/gitview"
	"whatcode/terminal-server/internal/shell"
)

// version is the number the app compares with the one it ships; scripts/build-terminal-server.sh sets it from VERSION.
var version = "1"

func main() {
	// Git runs this same program to ask for a user name or a password (see gitview.Askpass).
	if os.Getenv("WCGIT_ASKPASS") == "1" {
		gitview.Askpass(os.Stdout, os.Args[1:])
		return
	}
	port := flag.Int("port", 0, "port on 127.0.0.1 (0 picks a free one)")
	token := flag.String("token", os.Getenv("WCTERM_TOKEN"), "secret every request must carry")
	keep := flag.Int("keep", 0, "seconds to keep a session nobody is connected to (0: for ever)")
	idle := flag.Int("idle", 1800, "seconds with no session and no client before the server exits (0: never)")
	logs := flag.String("logs", "", "folder for the logs of jobs (default: a folder in the temporary folder)")
	showVersion := flag.Bool("version", false, "print the version and exit")
	flag.Parse()
	if *showVersion {
		fmt.Println(version)
		return
	}
	if len(*token) < 16 {
		fmt.Fprintln(os.Stderr, "wcterm: -token must be at least 16 characters")
		os.Exit(2)
	}
	ln, err := net.Listen("tcp4", fmt.Sprintf("127.0.0.1:%d", *port))
	if err != nil {
		fmt.Fprintln(os.Stderr, "wcterm:", err)
		os.Exit(1)
	}
	signal.Ignore(syscall.SIGHUP)
	mgr := shell.NewManager(os.Environ())
	mgr.KeepSecs.Store(int64(*keep))
	srv := newServer(*token, ln.Addr().(*net.TCPAddr).Port, mgr)
	if *logs != "" {
		srv.jobs.SetLogDir(*logs)
	}
	fmt.Printf("wcterm %s listening 127.0.0.1:%d\n", version, srv.port)
	go func() {
		for range time.Tick(time.Second) {
			srv.jobs.Reap()
			if mgr.Reap(time.Duration(*idle) * time.Second) {
				srv.shutdown()
				return
			}
		}
	}()
	go func() {
		<-srv.stop
		srv.jobs.StopAll()
		mgr.CloseAll()
		ln.Close()
	}()
	if err := http.Serve(ln, srv.handler()); err != nil {
		select {
		case <-srv.stop:
		default:
			fmt.Fprintln(os.Stderr, "wcterm:", err)
			os.Exit(1)
		}
	}
}

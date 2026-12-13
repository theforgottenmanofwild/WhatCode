package jobs

import (
	"errors"
	"fmt"
	"net/http"
	"os"
	"sort"
	"strings"

	"whatcode/terminal-server/internal/shell"
	"whatcode/terminal-server/internal/wire"
)

// Row is one line of the list the app shows on the Processes page.
type Row struct {
	ID         string `json:"id"`
	Kind       string `json:"kind"`
	Name       string `json:"name"`
	BelongsTo  string `json:"belongsTo"`
	Pid        int    `json:"pid"`
	StartTicks uint64 `json:"startTicks"`
	StartedAt  int64  `json:"startedAt"`
	Status     string `json:"status"`
	ExitCode   int    `json:"exitCode"`
	RssKb      int64  `json:"rssKb"`
	HasLog     bool   `json:"hasLog"`
	Busy       bool   `json:"busy"`
}

// Processes is everything this server runs: its jobs, its terminal sessions and itself.
func (t *Table) Processes() []Row {
	rows := []Row{{
		ID: "server", Kind: "terminal-server", Name: "Terminal server", Pid: os.Getpid(), StartTicks: shell.StartTicks(os.Getpid()),
		StartedAt: t.started.UnixMilli(), Status: "running", RssKb: shell.RssKb(os.Getpid()),
	}}
	t.mu.Lock()
	for _, j := range t.jobs {
		j.mu.Lock()
		exited, code := j.exited, j.code
		j.mu.Unlock()
		kind := j.spec.Kind
		if j.mode == "tracked" {
			kind = "job"
		}
		if kind == "other" {
			kind = "job"
		}
		row := Row{ID: "job:" + j.spec.ID, Kind: kind, Name: j.spec.Name, BelongsTo: j.spec.BelongsTo, Pid: j.pid,
			StartTicks: j.startTicks, StartedAt: j.started.UnixMilli(), Status: "running", ExitCode: code, HasLog: j.logPath != ""}
		if exited {
			row.Status = "exited"
		} else {
			row.RssKb = shell.RssKb(j.pid)
		}
		rows = append(rows, row)
	}
	t.mu.Unlock()
	for _, sess := range t.mgr.Sessions() {
		row := Row{ID: "session:" + sess.ID, Kind: "terminal", Name: "Terminal " + sess.ID, BelongsTo: sess.ID, Pid: sess.Pid,
			StartTicks: shell.StartTicks(sess.Pid), StartedAt: sess.Started.UnixMilli(), Status: "running", ExitCode: sess.ExitCode}
		if sess.Exited {
			row.Status = "exited"
		} else {
			row.RssKb = shell.RssKb(sess.Pid)
			row.Busy = sess.Busy
		}
		rows = append(rows, row)
	}
	sort.Slice(rows, func(a, b int) bool { return rows[a].StartedAt < rows[b].StartedAt })
	return rows
}

// StopProcess stops something from the list by its id. The server itself is not stopped this way (it has /shutdown).
func (t *Table) StopProcess(id string, force bool) (found bool, err error) {
	switch {
	case id == "server":
		return false, errors.New("use /shutdown to stop the server")
	case strings.HasPrefix(id, "job:"):
		return t.Stop(strings.TrimPrefix(id, "job:"), force), nil
	case strings.HasPrefix(id, "session:"):
		return t.mgr.CloseSession(strings.TrimPrefix(id, "session:"), force), nil
	}
	return false, fmt.Errorf("unknown id")
}

// ServeList lists everything the server runs: {"processes":[...]}.
func (t *Table) ServeList(w http.ResponseWriter, r *http.Request) {
	wire.WriteJSON(w, map[string]any{"processes": t.Processes()})
}

// ServeStop stops one thing from the list: POST /jobs/stop?id=job:x&force=1.
func (t *Table) ServeStop(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "POST only", http.StatusMethodNotAllowed)
		return
	}
	found, err := t.StopProcess(r.URL.Query().Get("id"), r.URL.Query().Get("force") == "1")
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	wire.WriteJSON(w, map[string]any{"found": found})
}

// Package wire holds the small pieces of the app's protocol that every view of the server shares: the control
// message, the exit message, the answer a view gives for a request that failed, and the helpers that read a request.
package wire

import (
	"encoding/json"
	"errors"
	"io/fs"
	"net/http"
	"regexp"
	"strconv"
	"syscall"
)

var idPattern = regexp.MustCompile(`^[A-Za-z0-9_-]{1,64}$`)

// ValidID says whether s can be the id of a terminal session or of a job.
func ValidID(s string) bool { return idPattern.MatchString(s) }

// WriteJSON answers a request with v as JSON.
func WriteJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(v)
}

// ClampInt reads a number from a request, gives def when it is not one, and keeps it between lo and hi.
func ClampInt(v string, def, lo, hi int) int {
	n, err := strconv.Atoi(v)
	if err != nil {
		return def
	}
	if n < lo {
		return lo
	}
	if n > hi {
		return hi
	}
	return n
}

// Control is the text message the app sends on a terminal, file, git or job connection to ask for something that is
// not input: resize, ping or close.
type Control struct {
	Type string `json:"type"`
	Cols int    `json:"cols"`
	Rows int    `json:"rows"`
}

// ExitMessage is what a connection is told when the program on it has ended.
func ExitMessage(code int) string {
	b, _ := json.Marshal(map[string]any{"type": "exit", "code": code})
	return string(b)
}

// Failure is a request that could not be done: a short code the app can word for a person, and a message.
type Failure struct {
	Code string
	Msg  string
}

func (f *Failure) Error() string { return f.Msg }

// Fail makes a Failure.
func Fail(code, msg string) *Failure { return &Failure{Code: code, Msg: msg} }

// Failed turns a system error into a short code the app can word for a person, and the system's own message.
func Failed(err error) *Failure {
	code := "failed"
	switch {
	case errors.Is(err, fs.ErrNotExist):
		code = "missing"
	case errors.Is(err, fs.ErrPermission):
		code = "denied"
	case errors.Is(err, syscall.ENOTDIR):
		code = "notdir"
	case errors.Is(err, syscall.ELOOP):
		code = "loop"
	}
	msg := err.Error()
	var pe *fs.PathError
	if errors.As(err, &pe) {
		msg = pe.Err.Error()
	}
	return &Failure{Code: code, Msg: msg}
}

// EncodeReply writes the answer to request id: the fields of out and "ok":true, or, for a failure, "ok":false with
// its code and message.
func EncodeReply(id int64, out map[string]any, bad *Failure) []byte {
	if out == nil {
		out = map[string]any{}
	}
	out["id"] = id
	if bad != nil {
		out["ok"] = false
		out["code"] = bad.Code
		out["error"] = bad.Msg
	} else {
		out["ok"] = true
	}
	b, err := json.Marshal(out)
	if err != nil {
		b, _ = json.Marshal(map[string]any{"id": id, "ok": false, "code": "failed", "error": "The answer could not be written"})
	}
	return b
}

// MustJSON is json.Marshal for a value that cannot fail to encode.
func MustJSON(v any) []byte {
	b, _ := json.Marshal(v)
	return b
}

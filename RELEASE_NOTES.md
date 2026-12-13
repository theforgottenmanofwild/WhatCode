<!--
  Release notes for the next stable release. Write them by hand.

  - Add bullet points under the sections that apply, for example:
      - Added a Time Format setting (Settings > Appearance) (@name)
    Markdown works: **bold**, `code`, [links](https://example.com);
    @user, #123 and bare GitHub links become links in the app.
  - You can write a sentence or two above the first heading; it is kept as an introduction.
  - Sections you leave empty are left out of the release.
  - When the "Stable release" workflow runs, everything below becomes the GitHub release
    description, and the app shows the same text on its update screen.
  - After publishing, this file is reset to the empty template.
-->

## ✨ Newly added

- **Command palette** (`Ctrl+Shift+P` / top-bar icon) searching all editor, app and Settings actions with recent items first
- **Project tasks** (`whatcode.tasks.json`) running in the terminal or background with built-in/custom problem matchers feeding into the Problems list
- **Debugging** via Debug Adapter Protocol for Python (`debugpy`) and Node.js (`js-debug`), with line breakpoints, step bar, call stack, variables and watches, and **Settings > Tools > Debuggers**
- **Search and replace in files** with include/exclude globs, per-file/line preview checkboxes and single-step undo
- **GitHub and GitLab** pull/merge requests and commit CI checks (**Settings > Tools > GitHub and GitLab**) with Keystore host-locked tokens
- **Remote language servers over SSH** configured per connection (**Settings > Tools > Remote connections > Language servers on a server**) plus **Terminal on \<connection\>**
- Optional **Assistant** (**Settings > Tools > Assistant**) to explain selected code, help with problems and draft commit messages, previewing everything before sending
- **Settings sync** (**Settings > Settings sync**) via a chosen folder or file with conflict prompts
- **Share diagnostics** (**Settings > Share diagnostics**) combining the error log and environment check with secrets and folder usernames redacted
- Wide-screen docked sidebar, hardware keyboard shortcuts (`F5`, `F6`–`F11`, `Alt+1..9`, `Ctrl+Alt+...`), and accessibility improvements (48dp touch targets, screen reader support for editor, gutter actions, tabs and terminal)

## 🚀 Improved

- Keep terminal sessions, preview servers and long jobs alive in the background (**Keep running in the background**) and offer to restart them after being stopped



## ⚙️ Changed



## 🧩 Bug fixes

- Decode chunked terminal server responses above ~2 KB so long job lists and logs (such as debugger installs) no longer fail
- Load Termux's `libtermux-exec.so` for language servers, installs and jobs so `#!/usr/bin/env` scripts run reliably
- Clear saved passwords and trusted identities when an imported backup moves a connection to a different address, and keep language server options/remote commands per device during sync



## 🧹 Removed



## 🔧 Under the hood

- Terminal server is v8 and split into `internal/` packages (`ws`, `shell`, `fsview`, `gitview`, `jobs`, `wire`, `wstest`), with only `main.go` and `server.go` at the root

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



## 🚀 Improved



## ⚙️ Changed



## 🧩 Bug fixes



## 🧹 Removed



## 🔧 Under the hood


- The terminal server is version 8 and is split into packages under `terminal-server/internal/` (`ws`, `shell`, `fsview`, `gitview`, `jobs`, with `wire` and `wstest` shared), each with its own tests; the root keeps only `main.go` and `server.go`, which check the token, host and origin and hand each request to its package. Nothing changes for the app: the addresses, messages and behavior are the same

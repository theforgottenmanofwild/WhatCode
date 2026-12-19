# Share diagnostics

Share diagnostics gathers the app's error log, phone and app details and the last environment check into one redacted text file so you can review every word before sharing it. Nothing leaves your phone until you tap **Share diagnostics** and choose an app.

## Opening it

Open **Settings > Share diagnostics** (under **About App**), or run **Settings: Share diagnostics** from the [command palette](../02-editing/09-command-palette.md).

The report is built fresh every time you open or return to the screen, so an **Environment check** you just ran is included automatically.

## What is in the file

- **Phone and app**: device manufacturer and model, Android version and API level, app version, target API level, supported ABIs, installed Alpine Linux release (or `not installed`) and bundled `proot` version.
- **Environment check**: the result and timestamp of the last saved **Environment check** from **Settings > Tools > Terminal > Environment check** (see [Terminal](../01-basics/05-terminal.md)).
- **Error log**: up to 48 KB from the end of the app's **Error log**. If the log is longer, earlier entries are omitted with `(earlier entries left out)`. Redaction runs before trimming so a multi-line secret is never cut in half.

## What is taken out

Before the report is shown or written, WhatCode automatically redacts:

- Private keys (`-----BEGIN ... PRIVATE KEY-----` blocks).
- URL logins and passwords (`scheme://user:pass@host`).
- Known token prefixes (`ghp_`, `gho_`, `ghu_`, `ghs_`, `ghr_`, `github_pat_`, `glpat-`, `sk-`, `xox...`, `npm_`, `AKIA`, `AIza` and JWTs starting with `eyJ...`).
- `Authorization`, `Proxy-Authorization`, `Bearer`, `Cookie` and `Set-Cookie` headers.
- Key-value pairs for `password`, `passwd`, `pwd`, `passphrase`, `passcode`, `secret`, `token`, `api_key`, `access_key`, `private_key`, `ssh_key`, `credential` and `cookie`, and CLI flags for `password`, `passwd`, `passphrase`, `token`, `secret` and `api-key` / `apikey`.
- Folder usernames (`/home/<user>`, `/Users/<user>` and `C:\Users\<user>`).
- `user@host` usernames (`<user>@host`).
- Long opaque mixed alphanumeric tokens of 40 or more characters.

No automatic filter catches everything, so read the report on screen before sending it.

## Reviewing and sharing

The screen displays the exact redacted report under **What is in the file** in selectable monospace text so you can read every line first. When you are ready, tap **Share diagnostics** to write `whatcode-diagnostics.txt` and open Android's Share sheet.

## When the app stops

If WhatCode crashes or stops responding, it shows a report instead of closing without a word, so a crash at start can still be read.

- **A crash in the app's own code** opens a screen titled **WhatCode stopped**, with a **Copy report** button and the report under it in selectable text. The report starts with the app version, your Android version and the phone's maker and model, then the name of the thread that failed and the stack trace, up to 40,000 characters. The crash is also written to the **Error log**, so it is in the next [Share diagnostics](#what-is-in-the-file) too.
- **A crash in native code, or the app freezing** never reaches the app's own code, so Android records it and WhatCode shows it the next time it starts (on Android 11 and newer). The report says **Crash in native code** or **Stopped responding**, with Android's description and, for a freeze, the trace it kept. Each one is shown once.

The screen uses plain system colors and views and none of the app's own settings, because any of them may be what failed. Nothing is sent anywhere: the report is only on your screen until you copy it, and you decide where to paste it. It is not redacted the way the diagnostics report is, so read it before you share it.

If the app crashed while reopening your files, it does not try again on the next start (see [Tabs](../02-editing/06-tabs.md)).

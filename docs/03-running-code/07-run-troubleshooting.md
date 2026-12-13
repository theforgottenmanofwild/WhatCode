# Run troubleshooting

Most problems with Run come from missing storage access, a language that is not installed, or Android's rules for the phone's shared storage. Here is what to do for each.

## "No such file or directory" when the run starts

- **Built-in (Alpine Linux):** Make sure WhatCode has **All files access** when running files from shared storage (`/storage/emulated/0`). See [Permissions and privacy](../06-reference/02-permissions-and-privacy.md).
- **Termux backend:** Termux cannot see `/storage/emulated/0` until it is allowed to. In the terminal, run `termux-setup-storage` once and allow **Files and media** (or **All files**) when Android asks. Then tap **Run** again.
- **Scripts starting with `#!/usr/bin/env` in Termux:** Termux has no `/usr/bin/env`, so scripts such as `#!/usr/bin/env node` fail without `libtermux-exec.so`. WhatCode sets `LD_PRELOAD=$PREFIX/lib/libtermux-exec.so` automatically for Termux jobs and language servers; if a custom script in a shell still hits this error, make sure `termux-exec` is installed in Termux and run it with `LD_PRELOAD=$PREFIX/lib/libtermux-exec.so`.

## "command not found"

The language or tool is not installed yet. Install it with `apk add` (Built-in Alpine Linux) or `pkg install` (Termux); [Installing languages](./06-installing-languages.md) lists the commands. If it is installed but has another name, long-press **Run** and change the command.

## "Permission denied" for `./gradlew` or a script

Android does not let files on the shared storage be run as programs, so `./gradlew` or `./build.sh` fails there even after `chmod +x`. Run them with their shell instead: long-press **Run** and change `./gradlew build` to `sh gradlew build`, or `./build.sh` to `sh build.sh` (Alpine Linux ships `sh` by default; `bash` requires `apk add bash` or Termux). A project that lives in the environment's home (`~`) does not have this problem.

## `npm install` fails with EPERM or "symlink"

The shared storage has no symbolic links, which npm uses for the programs of the packages. Either:

- add `--no-bin-links`: `npm install --no-bin-links`, then run scripts with `npx` or `node`, or
- keep the project in the terminal environment's home (`~`, such as `~/projects/app`), and open it from **Termux files** in the explorer.

Projects that build a lot of small files (Node, Rust, Gradle) are also much faster in `~` than on the shared storage.

## Built-in Linux checks and updates

If commands fail unexpectedly in the default **Built-in (Alpine Linux)** backend:

- Open **Settings > Tools > Terminal > Environment check** and run **Run quick check** or **Run full check**. It tests `proot` (including seccomp fallback), `apk`, Node.js/`npm`, and Python/`pip`, and lets you copy the result.
- If **Settings > Tools > Terminal** warns that your Alpine Linux installation is outdated, tap **Reinstall Alpine Linux (ends open sessions)** to update it.
- If a long job log or process list (over about 2 KB) fails with a chunked-transfer error or broken output on the **Termux** backend, update the terminal server from **Settings > Tools > Terminal > Update (ends open sessions)** so the client and `wcterm` server match. WhatCode reads chunked responses from `wcterm` and assembles them as UTF-8 bytes before displaying logs or job lists.

## The run asks again every time

**Don't ask again** was off when you tapped **Run**, or the command was forgotten. Long-press **Run**, turn **Don't ask again** on and tap **Run**.

## Run picked the wrong command or folder

Long-press **Run** and type the right command; it is remembered for the project. If the project folder is wrong, check [how the project is found](./01-run.md#how-the-project-is-found): the nearest parent folder with a project file wins, so a stray `package.json` or `Makefile` higher up can be picked. Opening the right folder in the sidebar stops the search there.

## The web view shows an error

- **For a dev server**, the program may still be starting: wait for it to print its address and tap **Try again**. If the program stopped, the terminal shows why.
- **For a page of a folder**, check the file is saved and is inside the folder that is served (see [The web view](./02-web-view.md#opening-a-page-of-a-folder)).
- **A blank page** often means a script failed: open **⋮ > Console**.

## The console cannot run my line

- **"Refused to evaluate a string as JavaScript"** or an `EvalError`: the page has a Content Security Policy that does not allow `unsafe-eval`, and a page like that forbids running text as code, which is what the console does. Run the line in a page without the policy, or add `'unsafe-eval'` to it while you test.
- **A name is not defined**: the variable is inside a function or a module script, or the page was reloaded since you made it. The console sees what the page's top level sees.
- **"waiting for the promise"** for a long time: the promise has not settled. After 30 seconds the console gives up on it and says so.
- **"The page did not answer"** or **"was reloaded before the promise settled"**: the page was reloading or had no document yet. Wait for it to load and run the line again.

## The program keeps running after I leave, or Android stopped it

Programs run in the terminal environment and keep going while WhatCode is closed, as long as sessions are kept (**Settings > Tools > Terminal > Sessions**). Tap **Run** again to stop a run and start it fresh, press **Ctrl+C** in the Run tab, close the tab with its **×**, or stop it from [Processes](../05-the-app/07-processes.md).

To help keep long runs alive when you switch apps or lock the screen, turn on **Settings > Tools > Terminal > Keep running in the background**, which keeps a notification visible while a session, server or job runs. If Android still stops WhatCode during a run, reopening the app shows a **Was stopped** dialog with a one-tap **Restart** button to restart the terminal server and re-run the last command.

For problems outside running code, see [Troubleshooting](../06-reference/04-troubleshooting.md).

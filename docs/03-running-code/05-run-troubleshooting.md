# Run troubleshooting

Most problems with Run come from Termux not reaching your files, a language that is not installed, or Android's rules for the phone's shared storage. Here is what to do for each.

## "No such file or directory" when the run starts

Termux cannot see the phone's shared storage (`/storage/emulated/0`, where **Internal storage** lives) until it is allowed to. In the terminal, run `termux-setup-storage` once and allow **Files and media** (or **All files**) when Android asks. Then tap **Run** again.

## "command not found"

The language or tool is not installed in Termux. Install it with `pkg install`; [Installing languages](./04-installing-languages.md) lists the commands. If it is installed but has another name, long-press **Run** and change the command.

## "Permission denied" for `./gradlew` or a script

Android does not let files on the shared storage be run as programs, so `./gradlew` or `./build.sh` fails there even after `chmod +x`. Run them with their shell instead: long-press **Run** and change `./gradlew build` to `bash gradlew build`, or `./build.sh` to `bash build.sh`. A project that lives in Termux's home (`~`) does not have this problem.

## `npm install` fails with EPERM or "symlink"

The shared storage has no symbolic links, which npm uses for the programs of the packages. Either:

- add `--no-bin-links`: `npm install --no-bin-links`, then run scripts with `npx` or `node`, or
- keep the project in Termux's home, such as `~/projects/app`, and open it from there.

Projects that build a lot of small files (Node, Rust, Gradle) are also much faster in Termux's home than on the shared storage.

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

## The program keeps running after I leave

That is on purpose: programs run in Termux and keep going while WhatCode is closed, as long as the terminal's sessions are kept (**Settings > Tools > Terminal > Sessions**). Tap **Run** again to stop it and start it fresh, press **Ctrl+C** in the Run tab, or close the tab with its **×**.

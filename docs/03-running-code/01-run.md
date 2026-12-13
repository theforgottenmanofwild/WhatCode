# Run

The **Run** button (▶) in the editor's top bar (or **`F5`** on a hardware keyboard) runs the file you are looking at. A page opens in the in-app web view, and any other file or project runs in the [terminal](../01-basics/05-terminal.md) with a command WhatCode suggests and you confirm once.

## What Run does

| The open file | What happens |
| --- | --- |
| Markdown (`.md`, `.markdown`) | Opens the [preview](../01-basics/02-using-the-editor.md#running-and-previewing), with what is in the editor now, saved or not. |
| HTML (`.html`, `.htm`) or SVG in a folder on the phone | Opens in the [web view](./02-web-view.md), with its styles, scripts and images. |
| HTML or SVG that is not saved yet | Opens in the preview. |
| A file of a language WhatCode knows how to run | Runs that file, for example `python3 main.py` or `go run main.go`. |
| A file in a project | Runs the project, for example `npm run dev` or `cargo run`. |
| Anything else | Asks you for the command. |

Unsaved changes are saved before anything runs, so the program always sees what you see. If the save fails or asks a question (such as an encoding that cannot hold every character), nothing runs; answer it and tap **Run** again.

A file needs a place on the phone's storage to be run: one opened from the [file explorer](../01-basics/03-file-explorer.md) or from a folder opened in the sidebar. A file that only Android's picker reached, such as one in a cloud app, can still be previewed but not run in the terminal.

## Confirming the command

The first time you run a project, a box shows:

- **Why** WhatCode chose the command, such as *Found package.json with a "dev" script*.
- **The folder** it runs in.
- **The command**, which you can change. It is one line; line breaks become spaces.
- **Don't ask again for this project** (or **for this file**, for a single file), on by default.
- **Or run a tool once**: the project's other [tools](./03-project-tools.md), such as **Install packages**, **Build** or **Test**. Tapping one runs it now and changes nothing.

Tap **Run** to start it. With **Don't ask again** on, the command is remembered and the next **Run** starts it straight away.

When WhatCode cannot work out a command, the same box opens with an empty field. Type the command that starts your program, such as `deno run main.ts` or `flutter run`.

## Changing the command

- **Long-press Run**, or choose **Change the run command** in the **⋮** menu, to see the box again with the remembered command in it.
- **Forget** in the box clears the command of that project, so the next **Run** asks again.
- **Settings > Tools > Terminal > Run** says how many projects and files have a remembered command, and **Forget the remembered commands** clears them all.

## Where it runs

Commands run in the terminal's quick panel under the editor, so the code and its output are on one screen. Run uses one tab of its own, the **Run tab**: each **Run** stops what is still running there (as **Ctrl+C** would), clears the screen, goes to the project's folder and starts the command. Your other tabs are left alone. If you closed the Run tab, a new one opens.

When the program prints the address of a page it serves, such as `http://localhost:5173/`, a bar above the terminal offers **Open in web view**. See [The web view](./02-web-view.md#programs-that-serve-a-page).

Run needs the terminal to be set up for anything but pages. If the terminal is off in Settings, Run says so and offers **Open settings**. The first run also goes through the terminal's [setup](../01-basics/05-terminal.md#setting-it-up) if it has not been done, and your terminal environment needs the language installed (see [Installing languages](./06-installing-languages.md)).

While a terminal session, preview server or job is running and you leave the app, **Settings > Tools > Terminal > Keep running in the background** shows a notification to keep it alive. If Android still stops WhatCode during a run, reopening the app shows **Was stopped** with a one-tap **Restart** button to restart the terminal server and start the last run command again. You can also check or stop running sessions, servers and jobs in [Processes](../05-the-app/07-processes.md).

## How the project is found

Starting at the open file's folder, WhatCode looks up through the parent folders (at most eight, and never above the folder opened in the sidebar) for the first one that holds one of these files. That folder is the project, and its command runs there.

| File found | Project | Run | Tools |
| --- | --- | --- | --- |
| `package.json` | Node | The `dev`, `start` or `serve` script, in that order. Without one, `node` with the `main` file, or `index.js`, `server.js`, `app.js` or `main.js` | Install packages, and the `build`, `test`, `lint` and `preview` scripts that exist |
| `go.mod` | Go | `go run .` | Build, Test, Vet, Tidy modules |
| `Cargo.toml` | Rust | `cargo run` | Build, Test, Check, Format |
| `manage.py` | Django | `python3 manage.py runserver` | Migrate, Test |
| `pom.xml` | Maven | Asks | Build, Test, Clean |
| `build.gradle` or `build.gradle.kts` | Gradle | `./gradlew run` (or `gradle run`) when the build uses the `application` plugin; Android apps ask | Build, Test, Clean, and **Build the debug app** for Android |
| `composer.json` (or `index.php` in the folder) | PHP | `php -S localhost:8000` when there is an `index.php` | |
| `CMakeLists.txt` | CMake | Asks | Configure, Build |
| `Makefile` | Make | `make run` when there is a `run:` target | Build, and Test and Clean when those targets exist |
| `pyproject.toml`, `requirements.txt` (or `.py` files in the folder) | Python | `python3` with `main.py`, `app.py`, `run.py` or `__main__.py` | Install requirements (or the project), and Test with pytest when there is a `tests` or `test` folder or `pytest.ini` |

For Node, the package manager follows the lock file: `pnpm-lock.yaml` uses pnpm, `yarn.lock` uses yarn, `bun.lock` or `bun.lockb` uses bun, and anything else npm. When there is a `dev`, `start` or `serve` script and no `node_modules` folder yet, the packages are installed first, so a fresh clone runs with one tap: `npm install && npm run dev`.

## Single files

A file of one of these languages runs on its own, in its own folder, even inside a project. The project's command is used instead where the project runs it better, as noted.

| File | Command |
| --- | --- |
| `.py` | `python3 file.py` (in a Django project, the project's command) |
| `.js`, `.mjs`, `.cjs` | `node file.js` (in a Node project with a dev server, the project's command) |
| `.ts`, `.mts` | `npx tsx file.ts` (npx fetches tsx the first time) |
| `.go` | `go run file.go`, or `go run .` inside a Go module |
| `.sh`, `.bash` | `bash file.sh` |
| `.rb`, `.php`, `.lua`, `.pl` | `ruby`, `php`, `lua` or `perl` with the file |
| `.r`, `.jl`, `.dart` | `Rscript`, `julia` or `dart run` with the file |
| `.java` | `java File.java`, a single-file program (a project with a run command uses that) |
| `.c`, `.cpp`, `.cc`, `.cxx` | Built with `clang` or `clang++`, then run (in a CMake project, the project's command) |
| `.rs` | Built with `rustc`, then run (in a Cargo project, `cargo run`) |

C, C++ and Rust programs are built into the terminal's temporary folder (`$TMPDIR/wcrun`), because Android does not let programs run from the phone's shared storage.

Files such as `.jsx`, `.tsx`, `.vue`, `.svelte`, `.css`, `.scss` and `.json` are not programs on their own, so Run uses the project's command for them.

An HTML file runs as a page, except `index.html` at the top of a Node project that has a dev server: that one starts the dev server, which is what serves it.

## The Run key

A **Run** key does the same as the button. It is not in the default rows; add it in the Key Editor. See [The key rows](../02-editing/01-key-rows.md#changing-the-keys). On a hardware keyboard, **`F5`** runs the open file or project.

If a run fails or asks for a missing command, see [Run troubleshooting](./07-run-troubleshooting.md).

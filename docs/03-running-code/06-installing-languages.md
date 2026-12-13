# Installing languages

Run starts programs with the languages and tools installed in your terminal environment, so install the ones your projects use once in the [terminal](../01-basics/05-terminal.md).

By default, WhatCode uses the **Built-in (Alpine Linux)** backend (`apk add`). If you switched **Settings > Tools > Terminal > Terminal backend** to **Termux**, use `pkg install` instead.

## Built-in (Alpine Linux) — default

| Language or tool | Install with | Gives you |
| --- | --- | --- |
| JavaScript and TypeScript | `apk add nodejs npm` | `node`, `npm`, `npx` |
| pnpm or yarn | `npm install -g pnpm` or `npm install -g yarn` | `pnpm`, `yarn` |
| Python | `apk add python3 py3-pip` | `python3`, `pip` |
| Go | `apk add go` | `go` |
| Rust | `apk add rust cargo` | `cargo`, `rustc` |
| C and C++ | `apk add clang` | `clang`, `clang++` |
| Make and CMake | `apk add make cmake` | `make`, `cmake` |
| Java | `apk add openjdk21` (or `openjdk17`) | `java`, `javac` |
| PHP | `apk add php` | `php` |
| Ruby | `apk add ruby` | `ruby`, `gem` |
| Perl | `apk add perl` | `perl` |
| Lua | `apk add lua5.4` | Lua 5.4 |
| git | `apk add git` | `git` |

Several packages at once work too: `apk add nodejs npm python3 go git`. Use `apk update` to refresh package lists, `apk search <name>` to find a package name, and `apk del <name>` to remove one.

## Termux (optional backend)

If **Terminal backend** is set to **Termux**:

| Language or tool | Install with | Gives you |
| --- | --- | --- |
| JavaScript and TypeScript | `pkg install nodejs` (or `nodejs-lts`) | `node`, `npm`, `npx` |
| pnpm or yarn | `npm install -g pnpm` or `npm install -g yarn` | `pnpm`, `yarn` |
| Bun | `pkg install bun` | `bun` |
| Deno | `pkg install deno` | `deno` |
| Python | `pkg install python` | `python3`, `pip` |
| Go | `pkg install golang` | `go` |
| Rust | `pkg install rust` | `cargo`, `rustc` |
| C and C++ | `pkg install clang` | `clang`, `clang++` |
| Make and CMake | `pkg install make cmake` | `make`, `cmake` |
| Java | `pkg install openjdk-21` (or `openjdk-17`) | `java`, `javac` |
| Kotlin | `pkg install kotlin` | `kotlinc` |
| Gradle and Maven | `pkg install gradle maven` | `gradle`, `mvn` |
| PHP | `pkg install php` | `php` |
| Ruby | `pkg install ruby` | `ruby`, `gem` |
| Perl | `pkg install perl` | `perl` |
| Lua | `pkg install lua54` | Lua 5.4 |
| Dart | `pkg install dart` | `dart` |
| R | `pkg install r-base` | `Rscript` |
| Julia | `pkg install julia` | `julia` |
| git | `pkg install git` | `git` |

Several at once work too: `pkg install nodejs python golang git`. On a fresh Termux, run `pkg upgrade` once first; `pkg search <name>` finds packages, and `pkg uninstall <name>` removes them.

## Good to know

- **A command with another name.** If a run says a command is not found right after installing, the program may have a slightly different name (Lua 5.4 can be `lua5.4`). Long-press **Run** and change the command.
- **Space.** Languages are large: Rust, Java and Julia each take hundreds of megabytes. For Termux, **Settings > Apps > Termux > Storage** on the phone shows what Termux uses; for the built-in environment, packages are stored inside WhatCode's app data.
- **Debugging.** Python (`debugpy`) and Node.js (`js-debug`) debuggers run inside the same terminal environment; see [Debugging](./05-debugging.md).
- **Still failing?** See [Run troubleshooting](./07-run-troubleshooting.md).

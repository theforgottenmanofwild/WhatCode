# Installing languages

Run starts programs with the languages and tools installed in Termux, so install the ones your projects use once, in the [terminal](../01-basics/05-terminal.md). Each takes one command.

## The commands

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

Several at once work too: `pkg install nodejs python golang git`.

## Good to know

- **Update first.** On a fresh Termux, run `pkg upgrade` once before installing, so the package lists are current.
- **Package names change** now and then. `pkg search <name>` finds the current one, for example `pkg search java`.
- **A command with another name.** If a run says a command is not found right after installing, the program may have a slightly different name (Lua 5.4 can be `lua5.4`). `ls $PREFIX/bin | grep lua` shows the names; then long-press **Run** and change the command.
- **Space.** Languages are large: Rust, Java and Julia each take hundreds of megabytes. **Settings > Apps > Termux > Storage** on the phone shows what Termux uses.
- **Removing one.** `pkg uninstall <name>`.

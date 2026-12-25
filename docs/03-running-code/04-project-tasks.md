# Project tasks

Define custom project commands in `whatcode.tasks.json`, run them in the terminal or in the background, and feed compiler or test errors straight into the Problems list.

## Creating `whatcode.tasks.json`

1. Open a folder on your phone's storage in the sidebar.
2. Open the **Run and terminal** panel (see [Project tools](./03-project-tools.md)) and tap **Create a tasks file** (or **Edit tasks** once the file exists), or run **Edit the project's tasks** in the [command palette](../02-editing/09-command-palette.md).
3. WhatCode creates `whatcode.tasks.json` at the root of the open folder with starter examples and opens it in the editor.

Tasks files only work for local folders on the phone that the terminal can reach. The file can be up to 64 KiB and list up to 50 tasks, each with a unique, non-empty `name`.

## Task fields

Each entry in the `"tasks"` array accepts these fields:

| Field | Required | Meaning |
| --- | --- | --- |
| `name` | Yes | Unique label shown in **Run and terminal** and the command palette. |
| `command` | Yes | Shell command to run. |
| `cwd` | No | Relative subfolder inside the project to run in (no leading `/` or `..`). Leave out or use `""` for the project root. |
| `run` | No | `"terminal"` (the default) to run in the terminal quick panel, or `"background"` to run as a background job of the terminal server. |
| `matcher` | No | How output lines are turned into problems: `"auto"` (the default), `"none"`, a built-in matcher name, an array of matcher names or a custom regex object. |

A custom matcher object has `pattern`, `file`, `line` and optional `column`, `severity` and `message`, where each number is the 1-based capture group in `pattern` (`0` or omitted when unused).

```json
{
  "tasks": [
    {
      "name": "Build",
      "command": "make",
      "cwd": "src",
      "run": "terminal",
      "matcher": "gcc"
    },
    {
      "name": "Typecheck in background",
      "command": "npx tsc --noEmit",
      "run": "background",
      "matcher": ["tsc", "eslint"]
    },
    {
      "name": "Custom check",
      "command": "./check.sh",
      "matcher": {
        "pattern": "^(.+?):(\\d+):(\\d+): (error|warning): (.+)$",
        "file": 1,
        "line": 2,
        "column": 3,
        "severity": 4,
        "message": 5
      }
    }
  ]
}
```

## Terminal vs. background tasks

- **Terminal tasks** (`"run": "terminal"`) run in the terminal quick panel under the editor in the Run tab while scanning output for problems. Once the command finishes, the shell stays open so you can carry on.
- **Background tasks** (`"run": "background"`) run as terminal-server jobs, so they keep running when you switch screens or leave the editor and appear on the [Processes](../05-the-app/07-processes.md) page.

WhatCode keeps the last 100,000 characters of a background task's output by default. Under **Advanced tasks** on **Settings > Runtime and tools > Debuggers** you can change that, how often the output is read, and how long a task goes on after the app stops reading it (120 seconds). While a background task is running, its row in **Run and terminal** says `running, tap to see`. Tap it (or run **Task output: \<name\>** in the command palette) to open live output, tap **Stop** to end it or tap **Problems** if any were found. After it finishes, **Output of \<name\>** stays in **Run and terminal** so you can check what it printed.

You can also start any task from the command palette with **Run task: \<name\>**.

## Problem matchers and the Problems list

Built-in matchers recognize output from eight common tools:

- `kotlin`
- `tsc`
- `javac`
- `gcc`
- `rust`
- `eslint`
- `python`
- `go`

With `"auto"`, WhatCode tries all eight built-in matchers in that order and takes the first match on each line. Use `"none"` to skip problem matching.

Up to 500 problems from tasks are kept at once; running a task again replaces that task's earlier problems. Problems from tasks appear in the editor's Problems list alongside [language server](../02-editing/07-language-servers.md#errors-and-warnings) diagnostics, and you can also open them from **Problems from tasks** in **Run and terminal** or the command palette. Tapping a row jumps straight to that file and line.

## Tasks from plugins

A [plugin](../06-plugins/01-using-plugins.md) can bring tasks of its own, declared in its `plugin.json` with the same fields as above. They are listed in **Run and terminal** and in the command palette with your project's tasks, and run in the same way.

- A task of a plugin is a command that runs in the terminal environment, so it does nothing until you tap **Allow** next to it under **Waiting for you** on the plugin's page. The review screen shows each command word for word before the plugin is installed.
- Switch the plugin off or remove it, and its tasks go.
- A plugin's tasks are not written to `whatcode.tasks.json`. They are listed while a folder of the phone is open, as for your own tasks.

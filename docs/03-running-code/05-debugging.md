# Debugging

Debug Python and Node.js files directly in the editor using line-number breakpoints, a step bar, call stack, variables and watches.

## Supported debuggers and installing

WhatCode supports two debuggers in **Settings > Runtime and tools > Debuggers**:

- **Python debugger** (`debugpy`, MIT licence, 5.4 MB) for `.py` and `.pyw` files.
- **Node.js debugger** (`js-debug`, MIT licence, 1.3 MB) for `.js`, `.mjs` and `.cjs` files.

Debuggers run inside your active [terminal](../01-basics/05-terminal.md) environment (Built-in Alpine Linux or Termux), so the terminal must be turned on. Nothing is downloaded until you tap **Install** in **Settings > Runtime and tools > Debuggers** or confirm the install prompt when starting a debug session. You can remove an installed debugger from the same settings page with **Uninstall**.

## Breakpoints

With line numbers turned on in the editor, toggle a breakpoint on any line in one of these ways:

- Tap the line number in the gutter.
- Press **`F9`** on a hardware keyboard.
- Choose **Toggle breakpoint on this line** in **⋮** or the [command palette](../02-editing/09-command-palette.md).
- Use the screen reader gutter action.

Breakpoints show as a red dot behind the line number and are saved per file. As you insert or delete lines, breakpoints move automatically with your code; deleting across a line that holds a breakpoint drops that breakpoint. Breakpoint changes made while a debug session is running are sent to the debugger right away.

## Starting and stepping

Open a Python or Node.js file stored on your phone and choose **⋮ > Debug this file**, press **`F6`** on a hardware keyboard or run **Debug this file** from the command palette. Any unsaved changes are saved before the debugger starts.

While debugging, a step bar appears below the editor showing the status (starting, running or where execution stopped) and buttons:

- **Continue** (`F8`) when stopped, or **Pause** while running
- **Step over** (`F10`)
- **Step into** (`F11`)
- **Step out** (`Shift+F11`)
- **Stop** (`Shift+F5`)
- **Details**

The line where execution is stopped is highlighted in yellow. All stepping and stop actions are also available in **⋮** and the command palette (**Continue debugging**, **Step over**, **Step into**, **Step out of this function**, **Stop debugging** and **Debugging details**).

## Call stack, variables, watches and output

Tap **Details** on the step bar (or choose **Debugging details** in **⋮** or the command palette) to open the **Debugging** dialog:

- **Call stack:** Lists up to 50 stack frames (by default) with function name, file and line. Tap any frame to jump to it in the editor and inspect its variables.
- **Variables:** Expands the **Local** scope automatically when stopped (by default). Tap any variable marked with `▸` to expand objects, arrays or other scopes.
- **Watch:** Tap **+ Add an expression** to evaluate an expression whenever the program stops. Watch expressions stay saved for the session; long-press one to remove it or tap **Remove all expressions** to clear them all.
- **Output:** Shows what the program printed (by default the last 8,000 characters are kept and can be selected and copied).

## Advanced choices

Under **Advanced debugging** on **Settings > Runtime and tools > Debuggers** you can choose which exceptions stop the program (uncaught ones by default, all of them, or never), the call stack depth, the most variables shown, the length of a value preview, how much output is kept and which variables open by themselves. The choice about exceptions applies when debugging next starts.

## What it does not do

- Only Python (`.py`, `.pyw`) and Node.js (`.js`, `.mjs`, `.cjs`) files launch debugging of the open file.
- Conditional breakpoints, logpoints and attaching to external remote processes are not supported.

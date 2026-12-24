# Processes

The **Processes** page lists everything WhatCode has started on your phone and lets you inspect logs, restart servers or stop processes.

## Opening the page

Open **Settings** and tap **Processes** under **Runtime and tools**. The list is read again every two seconds while the page is open.

## What is listed

Only what the app started itself:

- **Language servers**, one for each server and project folder.
- **Installs** of language servers, while they run.
- **Terminal sessions**, including both local shell tabs and SSH shells opened from the Remote screen.
- **Terminal server**, the server that runs the terminal, language servers, installs and jobs.
- **Preview server**, the web view's preview server while a page is open.
- **Git and build jobs**, including Git commands, Environment check runs, project tasks (`task-*`), debugger jobs (`debug-*`) and long in-app tasks such as creating or extracting archives.

A [plugin](../06-plugins/01-using-plugins.md)'s own script runs inside the app and is not a row of its own; switch the plugin off on the **Plugins** screen to stop it. What a plugin starts in the terminal environment, such as a build, a task or a language server it brings, is listed with the others by its kind.

Programs of other apps, and system programs, are never listed or stopped. See [Terminal](../01-basics/05-terminal.md), [Project tasks](../03-running-code/04-project-tasks.md) and [Debugging](../03-running-code/05-debugging.md) for what starts these jobs.

## What each row shows

The name, what it belongs to (a project, a file or a server; SSH shells show `SSH shell`), its state (`Starting`, `Running`, `Stopping`, `Stopped` or `Failed`, plus `a command is running` if busy), how long it has run, how much memory it uses and its PID. Memory is shown as `memory unknown` where Android does not let the app read it. Processes running inside the app show `inside the app`, and an SSH shell has no PID because it runs on another computer.

**Show** at the top picks one kind of process (`Everything` or a single category). Rows are grouped by kind.

## What you can do

- **Stop** asks the process to end and, if it has not ended after three seconds, ends it by force.
- **Force stop** ends it at once.
- **Restart** is offered for language servers and for the terminal server.
- **View log** shows what the process printed, with **Copy** and **Close** buttons.
- **Stop all** stops everything running in the list, whatever **Show** is set to, after asking.

A terminal session with a command still running asks again before it is stopped, because what the command has not saved is lost. Stopping the terminal server asks too, since the sessions, language servers and installs end with it.

A language server you stop stays stopped while its files stay open. It starts again when you restart it here, or when a file of it is shown after all its files were closed. Stopping an install cancels it and leaves nothing marked as installed.

Before the app ends a process it checks that the PID still belongs to the process it listed, so a PID reused by another program is never touched.

## Keeping processes alive in the background

In **Settings > Tools > Terminal**, turning on **Keep running in the background** keeps WhatCode's process alive with a foreground notification (**WhatCode is running**) while terminal sessions, preview servers or jobs are active after you leave the app. Tap **Stop keeping alive** on the notification to let Android stop keeping the app alive.

# Processes

The **Processes** page lists everything WhatCode has started on your phone and lets you stop it.

## Opening the page

Open **Settings** and tap **Processes** under **Tools**. The list is read again every two seconds while the page is open.

## What is listed

Only what the app started itself:

- **Language servers**, one for each server and project folder.
- **Installs** of language servers, while they run.
- **Terminal sessions**, with the SSH shells opened from the Remote screen.
- **The terminal server** that runs the terminal, the language servers and the installs.
- **The preview server** of the web view, while a page is open.
- **Git and build jobs** the terminal server runs for the app, and the checks of the Environment check screen.

Programs of other apps, and system programs, are never listed or stopped.

## What each row shows

The name, what it belongs to (a project, a file or a server), its state (starting, running, stopping, stopped or failed), how long it has run, how much memory it uses and its PID. Memory is shown as unknown where Android does not let the app read it. A row for an SSH shell has no PID, because it runs on another computer.

**Show** at the top picks one kind of process. Rows are grouped by kind.

## What you can do

- **Stop** asks the process to end and, if it has not ended after a few seconds, ends it by force.
- **Force stop** ends it at once.
- **Restart** is offered for language servers and for the terminal server.
- **View log** shows what the process printed, with a **Copy** button.
- **Stop all** stops everything in the list, whatever **Show** is set to, after asking.

A terminal session with a command still running asks again before it is stopped, because what the command has not saved is lost. Stopping the terminal server asks too, since the sessions, language servers and installs end with it.

A language server you stop stays stopped while its files stay open. It starts again when you restart it here, or when a file of it is shown after all its files were closed. Stopping an install cancels it and leaves nothing marked as installed.

Before the app ends a process it checks that the PID still belongs to the process it listed, so a PID reused by another program is never touched.

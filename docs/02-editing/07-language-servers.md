# Language servers

A language server is a program that understands one programming language. When the editor is connected to one, you get errors and warnings marked in your text, suggestions that know the language, information about the name under the cursor, go to definition, format document and rename symbol. WhatCode can install servers and run them on your phone in the terminal's environment, or connect to a server that runs somewhere else.

## Servers on this phone

The terminal has to be switched on (see **Settings > Tools > Terminal**). Servers are installed into the environment the terminal uses, the built-in Linux or Termux, and each environment keeps its own installs.

1. Open **Settings > Language servers** and tap a server under **Servers on this phone**.
2. Tap **Install**. A progress bar shows how far it is; **Cancel** stops it. If it fails, **Copy log** copies what the installer printed.
3. Open a file of one of the server's languages in a project.

A server being **Enabled** only means it is allowed to run. It starts when a file of its languages is on screen and, for servers that need a project, when a folder above the file holds the project's marker, such as `go.mod`, `package.json` or `Cargo.toml`. One copy runs for each project, and several servers can serve one file. The file has to have a path on the phone.

- **Max servers running at once** is 2 unless you change it. When it is reached, the server used longest ago with no open file is stopped; if all are in use, the new one waits.
- **Stop idle servers after** stops a server some time after its last file is closed.
- Each server's page has its startup timeout, initialization options as JSON, and switches for hover, completion, diagnostics and formatting.

The two TypeScript servers (TypeScript language server and VTSLS) are installed with TypeScript 6, because TypeScript 7 has no `tsserver` for them to start. Update keeps it at 6.

Some servers could not be confirmed to work on every phone. Their page says so.

## Remote servers: switching a language on

Use this when a server runs on another computer. A server on this phone needs no address.

1. Open **Settings** and tap **Language servers** (under **Tools**).
2. Find the language in the list and switch it on. The list holds every language the editor colors, except plain text.
3. Tap the address row and type where its server listens as `host:port`, for example `192.168.1.20:2087`. The port is a number from 1 to 65535.
4. Tap **Test connection**. A server that answers shows **Connected** with what it can do. If it does not, the page says why.

Each language has its own address, so you can use a different server for each one, or the same address for several languages. A language with its switch off is left alone: nothing is sent anywhere for its files.

## A server that only speaks over stdin and stdout

To reach a remote server, WhatCode uses a plain TCP socket. Many servers talk through their standard input and output instead. A tool such as `socat` can put such a server on a port on the computer that runs it. A server you install on the phone does not need this, because WhatCode talks to it through pipes:

```
socat TCP-LISTEN:2087,reuseaddr,fork EXEC:"your-server --stdio"
```

Then use that computer's address and port 2087 in WhatCode.

## A remote connection is not encrypted

A server on this phone gets the text of your files through pipes that never leave the phone. The text sent to a remote server goes as it is, and what the server answers comes back the same way. Use a network you trust, a VPN, or an SSH tunnel, and do not point a language at a server you do not trust. See [Permissions and privacy](../05-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

## What you get

A server on this phone is started when you show a file it serves, as described above. For a remote server, the editor connects the first time you show a file whose language is switched on. It tells the server about the file, sends your changes a moment after you stop typing, and tells it when you save. Files that are not on screen but still open in a tab stay known to the server, and a file is let go when its tab is closed. A text longer than 3,000,000 characters is not sent.

### Errors and warnings

What the server finds wrong is marked with a wavy line under the text: red for an error, and other colors for warnings, information and hints. The marks move as you type and are drawn again when the server sends its next answer. A problem that names no stretch of text is put on the word at that place. At most 1,000 problems are marked in a file, the most serious first.

**⋮ > Problems** lists them with their line and column. Tap one to go there. The entry shows how many errors and warnings there are.

### Suggestions

While you type, the server's suggestions are put in the completion list ahead of the words found in your files. A character that the server names, such as `.`, brings the list up at once. See [Word completion](../01-basics/02-using-the-editor.md#word-completion) and its settings.

### The ⋮ menu

When the language of the file on screen has a server switched on and connected, the **⋮** menu holds the entries the server can do:

- **Go to definition** opens the place where the name under the cursor is defined, in the same file or another one, and puts the cursor there. When there are several places you pick one. A file that is not open is opened for you, if it can be reached.
- **Show information** shows what the server knows about the name under the cursor, such as its type or its documentation, after any problems at the cursor.
- **Format document** lets the server tidy the whole file. Only the part that changes is replaced, so your folds and bookmarks stay and one **Undo** takes it back.
- **Rename symbol** asks for a new name and changes every place the server finds, in one step. Places in other open files are changed too, and those files are marked as unsaved. Files that are not open are not changed, and the message says how many were left out; open them and rename again. If you type in the file while the server works, nothing is changed and you can try again.
- **Reconnect language server** shows when the connection failed. The message about the failure is shown once.

Format and rename are left out when the file is read-only. An entry the server cannot do is not shown.

## Saving your choices

The choices for the servers on this phone, the limits and the remote addresses are part of [Import and export](../04-the-app/04-import-and-export.md), as the **Language servers** choices. What is installed is not.

## Seeing and stopping the servers

Every server the app starts, and every install, is listed on the [Processes](../04-the-app/07-processes.md) page, where you can stop, restart or read the log of each.

## When it does not work

See [Language servers do not connect](../05-reference/03-troubleshooting.md#language-servers-do-not-connect).

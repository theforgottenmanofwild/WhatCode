# Remote files

Remote files is a screen for the files on your servers: browse a folder, open a file in the editor and save it back, and make, rename, delete, upload and download things, over FTP, FTP with TLS (FTPS) or SFTP. For a server that speaks SSH it can also open a shell in the terminal screen.

The list looks like the [file explorer’s](./03-file-explorer.md): the folder’s name at the top (tap it for places, including phone storage, Termux and your other servers), search with kind chips, view and sort, and **⋮**; press and hold a row for its menu. Search here looks only in the folder showing.

Pull down on the list to read the folder again.

## Setting up a connection

**Settings > Tools > Remote connections** holds the saved connections. Tap **Add connection** and fill in the name, the protocol, the address, the port, the user and the start folder. For FTPS you choose explicit (the secure connection starts after hello, usually port 21) or implicit (it starts at once, usually port 990). **Test** says exactly what failed: the address was not found, the server refused or did not answer, the login was wrong, the server's key or certificate changed, or its certificate is not trusted.

- **Password.** It is kept encrypted with the Android Keystore. Choose **Ask each time** to type it when you connect instead; it is then kept only in memory until you tap **Disconnect** or the app is closed.
- **SSH keys.** For SFTP and SSH you can log in with a key instead. In the connection's box you can create a key pair on the phone (Ed25519, or RSA 4096), show and copy the public key to put on the server, or import a private key from a file, with its passphrase if it has one. Each connection picks which key it uses. A private key is never shown again after it is saved.
- **Trust.** The first time you connect to an SSH or SFTP server, WhatCode shows its host key fingerprint and asks if you trust it; for FTPS it shows the certificate. Only a server you trusted is used, and if what it shows changes later the connection is refused with a loud warning.
- **Plain FTP** is not encrypted. Saving one shows a warning, and the connection is marked **Not encrypted**.
- **Backups and sync.** Connection details and public keys are included in [Import and export](../05-the-app/04-import-and-export.md) and [Settings sync](../05-the-app/08-settings-sync.md), while passwords, private keys and trusted host identities never leave the phone. If an imported backup changes a connection's address, port or protocol, its saved password and trusted host identity are forgotten automatically for safety.

## Opening it

In the file explorer's menu, tap **Remote files** under **Storage**. Tap a connection to connect. The screen shows the folder, starting at the connection's start folder, with the folders first. A tap on a folder opens it, **..** goes up, and Back goes up a folder and from the top returns to the list of connections.

## Editing and saving

A tap on a file opens it in a tab of the editor, if it is text that can be saved back exactly as it was read. A file that is not text, is too big (over 8 MB), or would change when saved is not opened; download it instead. The tab remembers the connection and the path, so **Save** writes to the right place.

A save first checks that the file on the server is still the one you opened. If it was changed there, you are asked to replace it, throw your changes away and read it again, or save somewhere else. The new text goes to a part file next to the real one and is only swapped in at the end, so Cancel or a dropped connection leaves the old file as it was. If the connection drops at the very end you are told the file may or may not have been replaced. If the connection asked for its password each time and you have since disconnected, open Remote files and connect, then save again; your text stays in the tab.

## Changing things

Long press a row for **Open in editor** (on a file), **Open in code editor** (on a folder), **Rename**, **Copy**, **Move**, **Download** (on a file, to a place you pick) and **Delete**. See [Between the phone, Termux and servers](./03-file-explorer.md#between-the-phone-termux-and-servers). Pull the list down to read the folder again. The buttons above the list make a **New file** or **New folder**, **Upload** a file from the phone, **Refresh**, **Open folder**, open an **SSH shell** and **Disconnect**. Delete removes the file or folder and everything in it from the server for good. Long jobs show the progress box with a **Cancel**, and a dropped connection is connected again by itself for listing and for downloads.

## SSH shell

For SFTP and SSH connections, **SSH shell** opens a tab in the [terminal](./05-terminal.md) screen with a shell on the server, using the same login and the same trusted host key. It does not need Termux. When you have a remote folder open in the editor's sidebar, you can also open an SSH terminal tab directly in that folder from the [command palette](../02-editing/09-command-palette.md) (`Terminal on <connection>`). When the shell ends or the connection drops, the tab says so and **Reconnect** starts a new shell; a shell tab is not kept for the next start of the app.

## Opening a folder in the editor

**Open folder**, among the buttons above the list, makes the folder you are looking at the editor's folder. Long press a folder and tap **Open in code editor** to do the same for that one. The screen closes and the folder is shown in the sidebar's **Files** tree (see [Files and folders](../02-editing/03-files-and-folders.md#a-folder-on-a-server-or-in-termux)). It is remembered, so it is there again the next time you start the app.

## Language servers on a server

**Settings > Tools > Remote connections > Language servers on a server** lets you turn on language servers per SFTP or SSH connection and optionally specify a custom command. When you open a matching file in a remote folder, the language server starts over SSH in the project root using the server's login shell and standard input/output (nothing is installed on the server for you). See [Language servers](../02-editing/07-language-servers.md#language-servers-on-a-server-over-ssh).

## Tabs after a restart

The remote files that are open when you leave the app come back in their tabs the next time you start it, with the connection and path they had, so **Save** still writes to the right place. They are read one after the other, so the app does not wait on the network. A file that cannot be read, because the server did not answer or the connection is gone, is left out, and a message names it. If the connection asks for its password each time, connect once in Remote files first.

## What it does not do

- It does not copy or move directly from one server to another: the files pass through the phone.
- A server folder has no place on the phone, so [Git](./07-git.md) and Run do not work in it.

See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md) for what goes over the network and where passwords and keys are kept, and [Troubleshooting](../07-reference/04-troubleshooting.md#remote-files) when a connection fails.

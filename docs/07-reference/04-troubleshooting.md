# Troubleshooting

Quick answers for the problems people meet most. Each one points to the page with the full story. Problems with **Run** have their own page: [Run troubleshooting](../03-running-code/07-run-troubleshooting.md).

## Problems with files

### The file explorer is empty or does not show a folder

The explorer needs **All files access** to show the folders on the phone's storage. It asks the first time you open a folder that needs it. If you said no, allow it for WhatCode in Android's settings (the app's page under **Apps**, in its permissions or special access), then open the folder again. See [Getting started](../01-basics/01-getting-started.md#requirements).

### A file will not save

- A file you opened with **Open** is saved back to where it came from, because the app asks Android to remember access. If **Save** does not work for such a file, use **Save as** and choose a place. See [Files and folders](../02-editing/03-files-and-folders.md#working-with-files).
- A file opened from the **file explorer** or from a folder opened in the sidebar is saved with **Save** to its own place.
- A file that holds a character its encoding cannot hold asks a question before it is saved; answer it, and save again.

### Files I changed outside the app do not show

Tap **Rescan** in **Find file**, or **Refresh** in the sidebar's **Files** panel. With **Settings > Tools > Code editor > Files and recovery > Detect external file changes** on, a tab offers to reload when you come back to a file that changed on disk. See [Tabs](../02-editing/06-tabs.md#related-pages).

### I deleted something by mistake

**Move to Trash** keeps the item in **Trash**, and the **Undo** banner brings it back at once. **Delete** removes it permanently and cannot be undone. See [File explorer](../01-basics/03-file-explorer.md) and [File explorer settings](../05-the-app/05-file-explorer-settings.md).

### Extract stops, or says there is not enough room

Extracting checks the free space first, and stops an archive that unpacks to far more than its size. **Cancel** leaves no half-written file. See [APK files](../01-basics/04-apk-files.md).

### An archive asks for a password, or won't open

A locked zip, 7z or RAR asks for its password when you browse, open an entry or extract; **Wrong password** means the last one did not fit, so type it again. WhatCode keeps the password only in memory, for the archives you used last, and asks again after the app is closed. RAR support is experimental: RAR archives split into parts aren't supported, a RAR 4 password longer than 28 characters doesn't open, and `.rar` files can't be created. See [Browsing and extracting archives](../01-basics/04-apk-files.md#browsing-and-extracting-archives).

## Problems with editing

### Replace in files skipped a file or Undo last replace did not restore a file

A file is skipped during **Replace in files** if it changed on disk after the search, if its bytes cannot be written back in the same encoding, if the replacement text has characters its encoding cannot hold, or if the result would exceed the file size limit. Search again before replacing.

**Undo last replace** only restores files whose contents still match what the replace wrote (or an unfinished write). If you edited or saved a file afterward, **Undo last replace** leaves it alone and names it. See [Find and replace](../02-editing/02-find-and-replace.md).

### Tab does not insert a tab, or expands a word

After a snippet word or an Emmet abbreviation, **TAB** puts the code in instead of indenting. To turn that off, switch off **Expand with Tab** (snippets) or **Abbreviations** (Emmet) in **Settings > Tools > Code editor > Snippets**. See [Snippets](../01-basics/02-using-the-editor.md#snippets) and [Emmet abbreviations](../02-editing/08-emmet.md).

### An abbreviation does not expand

Press **Tab** right after the abbreviation, with nothing selected and no letter after the cursor. HTML only takes tag names HTML has, so a made-up word is left alone. In a `.js` or `.ts` file nothing expands; rename the file to `.jsx` or `.tsx` for JSX, and there it expands only where a tag can start (at the start of a line, or after `(`, `>`, `=` or `return`). In CSS the abbreviation must start a declaration inside `{ }`. If a hint shows above the cursor but **Tab** indents, check that **Abbreviations** is on. If you want **Tab** to jump between the empty attributes of what was written, choose **In the first empty place** under **Abbreviations**; the cursor otherwise ends at the end.

### The extra keys are gone

With a hardware keyboard connected, the two key rows are hidden because the keyboard has those keys. They come back when it is removed. To keep them showing, turn off **Settings > Tools > Code editor > Bars and chrome > Hide the extra keys with a hardware keyboard**. See [Using the editor](../01-basics/02-using-the-editor.md).

### The symbol keys changed

With **Change keys by language** on, the symbols follow the language of the open file. Turn it off in the **Key Editor** to use one layout everywhere. See [Keys by language](../02-editing/01-key-rows.md#keys-by-language).

### My settings are back to default

Import the backup you saved: **Settings > Import and export**. See [Import and export](../05-the-app/04-import-and-export.md).

## Problems with the terminal

### The setup stops at a step

With the default **Built-in (Alpine Linux)** backend, tap **Retry** or reinstall Alpine in **Settings > Tools > Terminal**. If you switched to the optional **Termux** backend, the setup stops at the first step that needs you (install Termux from GitHub, allow **Run commands in Termux environment**, or set `allow-external-apps=true` in Termux), and **Settings > Tools > Terminal > Termux status** shows each check with its fix. See [Terminal](../01-basics/05-terminal.md#setting-it-up).

### The terminal says Disconnected

A slim **Disconnected** bar appears when the connection to the server drops, and WhatCode reconnects by itself. Tap **Reconnect** to try at once. If the server will not start, **Settings > Tools > Terminal > Server** shows the last error and has **Restart** and **Reinstall**. See [Terminal](../01-basics/05-terminal.md#staying-connected).

### My shell ended when I left the app

Shells are kept for the time set in **Settings > Tools > Terminal > Sessions** (5 minutes, 30 minutes, 2 hours, never ending them, or a number of seconds you type). Choose the option that never ends them to keep shells until you close them yourself.

### "Was stopped" appears when reopening the app

Android stopped WhatCode while terminal sessions, servers or jobs were still running in the background. Tap **Restart** in the **Was stopped** dialog to relaunch what was interrupted, or turn on **Keep running in the background** in **Settings > Tools > Terminal** and allow notifications so Android keeps the foreground service running.

### A program opens a window that I cannot see

Programs that open a desktop window of their own (Tkinter, Qt, GTK) are not shown. Programs that show a web page are: see [The web view](../03-running-code/02-web-view.md#programs-that-serve-a-page).

### The web view console says it cannot run my line

A page with a Content Security Policy that forbids `unsafe-eval` does not let the console run text as code, and a name inside a function or a module is out of its reach. See [The console cannot run my line](../03-running-code/07-run-troubleshooting.md#the-console-cannot-run-my-line).

### Termux files will not save, or says the file changed

Saving a file from **Termux files** stops when the file was changed in Termux after you opened it, and asks: **Replace** keeps your text, **Discard mine** reopens the file as it is now, and **Save as…** keeps both. If the connection drops at the end of a save, the box **Not sure it was saved** keeps your text and offers **Save again**. A file of more than 2 MB, or one with bytes the editor cannot keep, opens read-only. See [Termux files](../01-basics/06-termux-files.md#editing-and-saving).

### I deleted something in Termux files by mistake

**Move to Trash** keeps it in the **Trash** of the screen's **⋮** menu, and **Undo** in the bar brings it back at once. **Delete** removes it for good. See [Termux files](../01-basics/06-termux-files.md#changing-things).

## Project tasks and debugging

### A project task does not run or shows no problems in the Problems list

Project tasks need a folder on the phone's storage open in the sidebar and a valid `whatcode.tasks.json` file at the top of that folder (`run` must be `"terminal"` or `"background"`, and `cwd` must stay inside the project).

If the **Problems** list stays empty after a task finishes, check that `matcher` in `whatcode.tasks.json` is not `"none"` and matches your tool's output (`gcc`, `go`, `javac`, `tsc`, `kotlin`, `eslint`, `python`, `rust` or a custom regex with `pattern`, `file` and `line`). See [Project tasks](../03-running-code/04-project-tasks.md).

### Debugger will not install or breakpoints are not hit

Python (`debugpy`) and Node.js (`js-debug`) debuggers install into the terminal environment (Built-in Alpine Linux or Termux) and need a working terminal setup and internet access. If installation fails, run **Settings > Tools > Terminal > Environment check** to inspect `proot`, `apk`, Node.js and Python.

Breakpoints apply only to supported files (`.py`, `.pyw`, `.js`, `.mjs`, `.cjs`) with a path on the phone's storage. Save the file before starting the debugger, and place breakpoints on executable lines rather than blank lines or comments. See [Debugging](../03-running-code/05-debugging.md).

## Remote files

### A connection fails

Open **Settings > Tools > Remote connections** and tap **Test**; it says what failed. **Address not found** means a typo or no internet. **Refused** means nothing listens on that port, for example FTPS implicit needs port 990 and SFTP needs 22. **Did not answer** may be a firewall. **Wrong login** is the user, the password or the key. See [Remote files](../01-basics/08-remote-files.md).

### The server has changed

The host key or certificate is not the one you trusted. This can happen when the server was reinstalled, but it can also mean someone is pretending to be it. Nothing was sent. If you are sure, choose **Forget the old one** and trust the new one when asked.

### A remote file will not save, or says it changed

The file on the server was changed after you opened it, so WhatCode asks before replacing it. Choose **Replace** to keep your text, **Discard mine** to read the server's version, or **Save as** to keep both. If the connection asked for its password each time, open **Remote files** and connect again first.

### A server folder in the sidebar says to connect first

The sidebar's **Files** tree cannot ask for a password or a trust question. Open **Remote files**, connect to the server once (this holds for a connection that asks for its password each time too), come back to the editor and tap **Refresh**. See [Files and folders](../02-editing/03-files-and-folders.md#a-folder-on-a-server-or-in-termux).

### Search in files, Find file, Git or Run do not work in a folder

**Search in files** and **Run** work only in a folder on the phone (and **Git** works in folders on the phone and Termux folders, not on remote servers). **Find file** is also off for a folder on a server, because reading a whole server is slow; browse it in the tree. To use them, open a folder on the phone instead.

### Termux or server tabs did not come back

A tab is left out when its file could not be read, and a message names the file and says why. A Termux file needs the Termux server to be running, so open **Termux files** once (or start the terminal) and open the file again. A server file needs its connection to still be saved. They are read after the other tabs, so they can take a moment, and they are added at the end of the tab bar. See [Tabs](../02-editing/06-tabs.md#termux-and-server-files).

## Language servers

### A server on this phone does not install or start

Open the server's page under **Settings > Tools > Language servers**. A failed install shows a short reason and **Copy log**, which copies what the installer printed. If every install fails, open **Settings > Tools > Terminal > Environment check**: it tests, step by step, whether the built-in Linux can run its programs, **apk**, Node.js with **npm** and Python with **pip**, and the result can be copied. A server marked as not confirmed may have no build for your phone's processor.

An installed server starts only when a file of its languages is on screen, the file has a path on the phone, and, for servers that need a project, a folder above the file holds the project's marker, such as `go.mod` or `package.json`. The status in the editor says when it is waiting because **Max servers running at once** is reached, and **Settings > Runtime and tools > Processes** shows what is running, with **View log** for a server and **Restart**. Check that the server is **Enabled** on its page.

**Could not find a valid TypeScript installation** (or, in the editor, that TypeScript 7 has no tsserver) means a server was installed with TypeScript 7. Open the server's page, tap **Check for update**, then **Update**; it installs TypeScript 6.

### Remote language server over SSH does not start

The language server binary must already be installed on the remote server and be on its login `PATH` (WhatCode does not install servers over SSH). Open the SFTP or SSH connection once in **Remote files** first so the server is trusted and your login is available, then switch the server on under **Settings > Tools > Remote connections > Language servers on a server**. If the binary is outside the login `PATH`, set a custom one-line command there. See [Language servers on a server over SSH](../02-editing/07-language-servers.md#language-servers-on-a-server-over-ssh).

### Language servers do not connect

This is about a remote server, one you gave an address. Open **Settings > Tools > Language servers**, open the **Remote servers** part, switch the language on, check the `host:port` and tap **Test connection**; the page says why a connection failed. The phone and the computer must be on the same network or reach each other some other way, and the computer's firewall must let the port through. The address is the computer's address, not `localhost`, unless the server runs on the phone. A server that only speaks over stdin and stdout needs a tool such as `socat` to put it on a port. After a failure, **⋮ > Reconnect language server** tries again. See [Language servers](../02-editing/07-language-servers.md).

### Errors or suggestions do not show

Look at the first words of the status bar; they say why. **LSP: set up** means no server is installed for the language: tap the words, then **Install**. **LSP: off** means it is installed but switched off. **LSP: terminal off** means the terminal that runs servers is off: tap the words, then **Terminal settings**. **LSP: no project** means the server wants a project: open the project's folder, or put the file it looks for (such as `package.json` or `go.mod`) next to the file. **LSP ✖** means it could not start; tap the words, then **Log**. Nothing at all means the language has no server. A server on this phone needs a file with a path on the phone, and a text longer than 3,000,000 characters (by default) is not sent to a server. For a remote server, check that the file's language, shown in the status bar, is the one you switched on, and that **⋮** has entries such as **Go to definition**; if it has none, the connection is not ready. When a server works but a feature is missing, open **⋮ > More language server actions… > Servers of this file** (it shows once a server of the file is working) to see what each server of the file can do and what is switched off on its page (see [Servers of this file](../02-editing/07-language-servers.md#servers-of-this-file)).

### Names are not colored by what they are

Semantic colors need a server that can do them, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**). Then check that **Semantic colors** is on under **Settings > Tools > Language servers > Editing** and on the server's own page, and that the file is not longer than **Biggest file**. A server that is still reading the project sends the colors when it has finished. Only names get these colors: keywords, strings, numbers and comments keep the built-in colors, and a variable that can change is drawn in the ordinary text color. With **Syntax highlighting** off under **Settings > Appearance** the text keeps one color, and the server's colors are not drawn either; they come back when you switch it on. See [Semantic colors](../02-editing/07-language-servers.md#semantic-colors).

### No types or parameter names beside the code

Inlay hints need a server that can give them, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**), and **More language server actions…** in **⋮** shows **Hide inlay hints** or **Show inlay hints** only when it can. Then check that **Inlay hints** is on under **Settings > Tools > Language servers > Editing** and on the server's own page, that **Which hints** is not set to the other kind, and that the file is not longer than **Biggest file for hints**. A line shows nothing while you are typing on it (**Hide hints and lenses on the line you type on**); move the cursor to another line. A server that is still reading the project sends hints when it has finished. A hint appears only where the server has something to say: TypeScript, for instance, writes parameter names for literal arguments only, unless you set `includeInlayParameterNameHints` to `all` in the **Initialization options** of the TypeScript language server (VTSLS and TypeScript 7 take their hint settings from the app). See [Inlay hints](../02-editing/07-language-servers.md#inlay-hints).

### No "3 references" or "Run test" beside the code

Code lens needs a server that can give it, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**), and **More language server actions…** in **⋮** shows **Hide code lens** or **Show code lens** only when it can. Then check that **Code lens** is on under **Settings > Tools > Language servers > Editing** and on the server's own page, that **Which lenses** is not set to the other kind, and that the file is not longer than **Biggest file for code lens**. A line shows nothing while you are typing on it; move the cursor to another line. A lens whose words are faint was asked for before your last change and cannot be tapped until the new words arrive. A count such as `3 references` is filled in by the server only for the lenses on and around the screen, so scroll a little and wait a moment. TypeScript and JavaScript show them on classes, interfaces, methods and properties, not on every function. See [Code lens](../02-editing/07-language-servers.md#code-lens).

### "Symbols in the project" is missing or finds nothing

The entry in **⋮** shows only when a server of the file on screen can search the project, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**). Check that **Definitions, references and symbols** is on on the server's own page. Nothing is listed until you type something. A server that has not read the project yet answers that it has not loaded it, or finds nothing at first; wait for the status bar to stop showing its work and type again. With **Types and functions only** chosen under **Settings > Tools > Language servers > Editing** variables, constants and fields are left out, and only the best **Most symbols listed** are shown. Servers only know the files of their own project, so a file outside the project folder is not found. See [Symbols in the project](../02-editing/07-language-servers.md#symbols-in-the-project).

### "Call hierarchy" or "Type hierarchy" is missing or empty

The entries are in **More language server actions…** in **⋮**, and show only when a server of the file can give them, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**). Check that **Call and type hierarchy** is on under **Settings > Tools > Language servers > Editing** and on the server's own page. Not every server has them. Put the cursor on the name itself, not on a blank place or a keyword; a message says when there is nothing there. A server that has not read the project yet answers late or with nothing, so wait for the status bar to stop showing its work and try again; a line marked `!` says why a name failed and a tap on it asks again. A name marked `↻` is the same as one above it and is not opened again, and one marked `⋯` is as far down as **Deepest hierarchy level** allows. See [Call and type hierarchy](../02-editing/07-language-servers.md#call-and-type-hierarchy).

### Expand selection takes only the usual steps

A server's steps are used only when a server of the file can give them, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**). Check that **Smarter expand selection** is on under **Settings > Tools > Language servers > Editing** and on the server's own page. The server is asked a moment after the cursor rests with nothing selected, so press the key after the pause, and again after typing. A file of more than 1,000,000 characters gets none. Not every server has them. See [Expand selection](../02-editing/07-language-servers.md#expand-selection).

### Folding shows only the usual blocks

A server's blocks are used only when a server of the file can give them, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**). Check that **Folding from servers** is on under **Settings > Tools > Language servers > Editing** and **Folding blocks** on the server's own page, and that **Code folding** is on under **Settings > Tools > Code editor > Navigation**. The server is asked a moment after you stop typing, so wait a little. A block still has to hide at least **Minimum hidden lines**, and a file over 200,000 characters or with a very long line is not folded at all. Not every server has them. See [Folding blocks](../02-editing/07-language-servers.md#folding-blocks).

### The status bar path does not come from the server

The path is the server's only when a server of the file can give an outline, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**). Check that **Breadcrumbs from servers** is on under **Settings > Tools > Language servers > Editing**, **Definitions, references and symbols** on the server's own page, and **Show the current scope** under **Settings > Tools > Code editor > Bars and chrome**. The server is asked a moment after you stop typing, so wait a little. Until it answers, or when it has nothing, the path is the one found from the indentation. A file over 200,000 characters shows none. See [Breadcrumbs](../02-editing/07-language-servers.md#breadcrumbs).

### A link in the text does not open a card

Links come from a server of the file, so first look at the status bar: the server has to be working (see **Errors or suggestions do not show**), and not every server finds links. Check that **Links from servers** is on under **Settings > Tools > Language servers > Editing**, and **Links in the text** on the server's own page. A faint dotted line under the text shows that a link was found; **Underline links** switches it off, though a tap still works. The server is asked a moment after you stop typing, so wait a little. A plain `http://` address opens with a second tap through clickable links, not through a card. A file over 200,000 characters has no links. See [Links in the text](../02-editing/07-language-servers.md#links-in-the-text).

### Tapping an error opens nothing

**What opens it** under **Settings > Tools > Language servers > Tap popup** may be set to nothing. The underline has to be of a kind that **Underline** marks; hints are left out unless you choose everything. Tap the wavy line or the words after the end of its line.

## Problems with Git

### Git does not show changes for a folder

Git works on folders on your phone's storage once **All files access** is granted. If the panel still says **Open a folder**, open a project folder in the explorer first. See [Git](../01-basics/07-git.md#getting-started).

### Push or pull asks for a password and fails

Most hosts no longer accept an account password; use a personal access token as the password. Turn on **Remember logins** in the Git screen's **Settings** so git keeps it. For HTTPS remotes, Eclipse JGit handles authentication directly inside WhatCode. See [Git](../01-basics/07-git.md).

## Online tools

### Pull requests and CI says token missing or commit not on GitHub/GitLab

Turn on **GitHub and GitLab** in **Settings > Tools > GitHub and GitLab** and save a personal access token for the host. Tokens are locked to their exact host, so if you change the GitLab host, re-enter the token.

If CI reports that the commit is not on GitHub or GitLab yet, your current local commit has not been pushed to the remote; push your branch and reopen or refresh **Pull requests and CI**. See [Pull requests and CI](../04-online-tools/01-pull-requests-and-ci.md).

### Assistant says not ready or key lost after changing address

Open **Settings > Tools > Assistant** and check that **Assistant** is on, the address starts with `https://`, a model name is set and an API key is saved. A server on this phone (`http://127.0.0.1` or `localhost`) takes no key, but must be running. API keys are locked to the exact host of the saved address, so changing the address to another host requires re-entering the key. See [Assistant](../04-online-tools/02-assistant.md).

### Assistant shows no list of models, or its replies cannot be read

The list is read from the `/models` path of **Address**. Check that the address is right and, unless the server is on this phone, that a key is saved for it. A service that offers no list still works: type the model's name.

If the agent says the model's replies could not be read, ask again or pick another model. The message ends with the problem and the last part of the reply, which is worth including in a bug report.

## Plugins

### A plugin does nothing

Open it on the **Installed** tab and check, in this order:

- **On** is switched on. A plugin that is off holds no permission and does not start.
- **Now** says it is running, or why it was stopped. A plugin starts only on the events under **When it starts**, so one that waits for a command does nothing until you run it from the [command palette](../02-editing/09-command-palette.md).
- **Log and errors** shows what the plugin wrote and every error it hit. An error with the code `permission_denied` names the permission it is missing: an **Optional** permission may be switched off under **Permissions**, and one marked as waiting for its first use is asked for when the plugin tries to use it.

See [Using plugins](../06-plugins/01-using-plugins.md#a-plugins-page).

### A plugin was stopped

A plugin that goes over a limit is stopped and the app goes on. **Log and errors** says which limit it hit. Tap **Start again**, or raise the limit under **Limits** on its page if the plugin needs more time or memory. See [Limits](../06-plugins/01-using-plugins.md#limits).

### A task or a language server from a plugin does not run

Tasks and language servers that a plugin declares start programs on this device, so they do nothing until you tap **Allow** under **Waiting for you** on the plugin's page. A language server also needs its program to be installed in the terminal environment, and the terminal to be on. See [Plugin permissions](../06-plugins/02-plugin-permissions.md#asking-again-on-first-use).

### A plugin update does not install by itself

A newer version installs by itself only when it asks for nothing more than the one you approved. One that asks for more says **Update waits for you** on its card and needs **Review version**; a plugin built from source, or one whose developer turned `autoUpdate` off, says **Update available** and needs **Get**. If GitHub's request limit was used up, the check waits in a queue and runs again when the limit is lifted. See [Updates](../06-plugins/03-finding-and-updating-plugins.md#updates).

### I cannot find or install a plugin

Type at least two letters or digits in the search. A result marked **Not checked lately** could not be read at the last check. If the list will not load, check your connection: plugins are read from GitHub only. A link or a repository that has no versions offers **The default branch**. See [Finding and updating plugins](../06-plugins/03-finding-and-updating-plugins.md).

### A folder was not loaded as a plugin

The message says why. The usual causes are a mistake in `plugin.json` (see [The plugin.json file](../06-plugins/05-plugin-manifest.md)), a plugin id that differs from the one already loaded from that folder, or a folder that could not be read. In developer mode, a version that breaks after a save leaves the plugin as it was and says why in its log. See [Writing plugins](../06-plugins/04-writing-plugins.md#developer-mode).

### Where are a plugin's settings?

A plugin's settings page is under **Settings of this plugin** on its page, and as **`<plugin name>: Settings`** in the command palette. Removing a plugin deletes its settings and everything it saved. If you imported a backup, data for plugins that are not installed yet is kept until you install them.

## When the app stops

### WhatCode stopped

When the app crashes it opens a screen titled **WhatCode stopped** with a **Copy report** button. A crash in native code, or the app freezing, is shown the next time WhatCode starts (on Android 11 and newer). Copy the report and send it on the [Discord server](https://discord.gg/bJxwDj492x) or in the Forums. If the crash happened while reopening your files, the app does not try again on the next start and begins on the file explorer. See [When the app stops](../05-the-app/09-diagnostics.md#when-the-app-stops).

## Problems with updates and sync

### Settings sync says both sides changed (Conflict) or file ignored

**Conflict** means both this device and the sync file changed since the last sync, or the file already held different settings the first time you synced with it. Open **Settings > Settings sync** and choose **Use the settings of this device** or **Use the settings in the file**.

If the file is blocked or entries are ignored, check that the file is a WhatCode settings file (a zip, or the JSON text of earlier versions). Entries from a newer version of WhatCode that this version does not recognize are skipped rather than overwriting known settings. See [Settings sync](../05-the-app/08-settings-sync.md).

### The update does not install

An update must be signed with the same key as the installed app. If you installed a build that someone else compiled, uninstall it and install an official APK from the [download page](/download). Android also needs **Allow from this source** turned on for WhatCode. See [Updating the app](../05-the-app/02-updating.md#if-the-install-fails).

### A nightly build did not replace my stable one

Android only installs an update with a higher build number. A nightly build always has a higher number than the stable release before it, but a stable build you downloaded last week will not replace a nightly built yesterday. See [Release channels](../05-the-app/01-release-channels.md).

## Problems with screen control

### An action cannot tap or read the screen, or does not start

Open **Settings > Tools > Screen control** and tap **Check that it works**. The message says what is missing. With Wireless debugging the phone has to be on Wi-Fi to start the helper, for instance after a restart, and Android may ask you to allow the network. If it was not used for a long time, Android can drop the pairing: tap **Remove pairing**, then **Set up**.

### The pairing code is not accepted

Each time the pairing dialog opens it shows a new code. Leave it open and type that code into the WhatCode notification. Allow notifications for WhatCode if none appears.

## Still stuck?

Open **Settings > Share diagnostics** ([Diagnostics](../05-the-app/09-diagnostics.md)) to review and share a redacted report with your phone and app details, last Environment check and error log. Then ask on the [Discord server](https://discord.gg/bJxwDj492x), or report a bug or ask for a feature in the Forums on the website.

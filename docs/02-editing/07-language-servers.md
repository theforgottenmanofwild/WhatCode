# Language servers

A language server is a program that understands one programming language. When the editor is connected to one, you get errors and warnings marked in your text with the reason one tap away, quick fixes, suggestions that know the language, the signature of the call you are typing, names colored by what they are, the types and parameter names written faintly beside the code, information about the name under the cursor, go to definition and references, a search for a name anywhere in the project, who calls a function and what it calls, the parents and children of a class, format document and rename symbol. WhatCode can install servers and run them on your phone in the terminal's environment, or connect to a server that runs somewhere else.

## Servers on this phone

The terminal has to be switched on (see **Settings > Tools > Terminal**). Servers are installed into the environment the terminal uses, the built-in Linux or Termux, and each environment keeps its own installs.

1. Open **Settings > Tools > Language servers** and tap a server under **Servers on this phone**. When you open a file of a language that has servers and none is installed, a card offers this too: **Set up** goes to the server's page, **Later** closes it until the app is started again, **Never ask** switches the offer off (**Offer to set up a server** brings it back).
2. Tap **Install**. A progress bar shows how far it is; **Cancel** stops it. If it fails, **Copy log** copies what the installer printed. If the terminal is off, the page has a button that opens its settings.
3. Open a file of one of the server's languages.

A server being **Enabled** only means it is allowed to run. It starts when a file of its languages is on screen and, for servers that need a project, when a folder above the file holds the project's marker, such as `go.mod`, `package.json` or `Cargo.toml`. A server that can work on a single file, such as the TypeScript, Go, C, Python and Luau servers, also starts for a file in no project, in the open folder or the file's own folder; **Work on files outside a project** turns that off. One copy runs for each project, and several servers can serve one file. The file has to have a path on the phone.

- **Max servers running at once** is 2 unless you change it. When it is reached, the server used longest ago with no open file is stopped; if all are in use, the new one waits.
- **Stop idle servers after** stops a server some time after its last file is closed.
- **Start servers only when needed** is on unless you change it. When it is off, **Stop idle servers after** does nothing and a started server stays until the limit pushes it out.
- Each server's page has its startup timeout, initialization options as JSON, and switches for hover, completion, signature help, diagnostics, quick fixes, definitions and references, call and type hierarchy, smarter expand selection, folding blocks, formatting, semantic colors, inlay hints, code lens and links in the text. The switch for definitions, references and symbols also covers the search for symbols in the project, and **Call and type hierarchy** covers the two hierarchies.

The two TypeScript servers (TypeScript language server and VTSLS) are installed with TypeScript 6, because TypeScript 7 has no `tsserver` for them to start. Update keeps it at 6.

Some servers could not be confirmed to work on every phone. Their page says so. When Termux is selected as the terminal environment, server and installer jobs load `libtermux-exec.so` so scripts starting with `#!/usr/bin/env` run properly.

## Language servers on a server over SSH

When you edit files over SFTP or SSH (see [Remote files](../01-basics/08-remote-files.md)), WhatCode can start language servers directly on that remote server over SSH, in the remote project folder, so the server sees the whole project there.

Open the connection once in **Remote files** first so the server is trusted and your login is available. Nothing is installed for you on the remote server: the server program must already be installed there and on its login path, or given a custom command.

1. Open **Settings > Tools > Remote connections > Language servers on a server**.
2. Choose an SFTP or SSH connection.
3. Switch on each server you want to run there. Every server switch is off by default.
4. Optionally tap the **Command:** row under an enabled server to type a custom launch command (one line, up to 300 characters) if the binary is outside the login path or needs extra flags. Leave it empty to use the usual command. The command runs in the project folder through the server's login shell and must speak the language server protocol on standard input and output.

During [Settings sync](../05-the-app/08-settings-sync.md), per-connection server switches sync across devices while custom command overrides stay per-device. To open an SSH terminal tab directly in the open folder on that server, run **Terminal on \<connection\>** from the [Command palette](./09-command-palette.md).

**Return to default** at the bottom of that page switches off every server on the chosen connection and forgets the commands typed for it. Other connections are not changed.

## Remote servers: switching a language on

Use this when a server runs on another computer. A server on this phone needs no address. A language switched on here uses its remote server instead of one on this phone.

1. Open **Settings > Tools > Language servers**.
2. Open the **Remote servers** part, find the language in the list and switch it on. The list holds every language the editor colors, except plain text. If the language has no address yet, a box asks for it at once.
3. Otherwise tap the address row and type where its server listens as `host:port`, for example `192.168.1.20:2087`. The port is a number from 1 to 65535.
4. Tap **Test connection**. A server that answers shows **Connected** with what it can do. If it does not, the page says why.

Each language has its own address, so you can use a different server for each one, or the same address for several languages. A language with its switch off is left alone: nothing is sent anywhere for its files.

## A server that only speaks over stdin and stdout

To reach a remote server, WhatCode uses a plain TCP socket. Many servers talk through their standard input and output instead. A tool such as `socat` can put such a server on a port on the computer that runs it. A server you install on the phone does not need this, because WhatCode talks to it through pipes:

```
socat TCP-LISTEN:2087,reuseaddr,fork EXEC:"your-server --stdio"
```

Then use that computer's address and port 2087 in WhatCode.

## A remote connection is not encrypted

A server on this phone gets the text of your files through pipes that never leave the phone. The text sent to a remote server goes as it is, and what the server answers comes back the same way. Use a network you trust, a VPN, or an SSH tunnel, and do not point a language at a server you do not trust. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

## What you get

A server on this phone is started when you show a file it serves, as described above. For a remote server, the editor connects the first time you show a file whose language is switched on. It tells the server about the file, sends your changes a moment after you stop typing, and tells it when you save. Files that are not on screen but still open in a tab stay known to the server, and a file is let go when its tab is closed. A text longer than 3,000,000 characters is not sent.

### The status bar

The first words of the status bar say how the server of the file on screen is doing. Tap them for a card that says more and has the button that helps.

| Words | Meaning |
| --- | --- |
| **LSP …** | The server is starting. |
| **LSP ✓** | It is working and has found nothing wrong. |
| **✖2 ⚠1** | It is working, and found 2 errors and 1 warning. While it is busy, the words start with `LSP` and what it does, such as `LSP Indexing 40%`, followed by the counts. |
| **LSP ✖** | It could not start or stopped. The card has **Try again** and **Log**. |
| **LSP: set up** | Servers exist for the language but none is installed. The card has **Install**. |
| **LSP: off** | A server is installed but switched off. The card has **Switch on**. |
| **LSP: terminal off** | The terminal that runs servers is off. The card has **Terminal settings**. |
| **LSP: no project** | The server wants a project. Open the project's folder, or put the file it looks for next to the file. |
| **LSP: no path** | The file has no path on the phone, so a server on the phone cannot be given it. |

Nothing is shown for a language that has no server. **State and counts in the status bar** and **Say why nothing works** switch these words off.

### Errors and warnings

What the server finds wrong is marked with a wavy line under the text: red for an error, yellow for a warning, blue for information, grey for a hint. The marks move as you type and are drawn again when the server sends its next answer. A problem that names no stretch of text is put on the word at that place. At most 1,000 problems are marked in a file, the most serious first.

- **The words of an error** are also written after the end of its line, in the same color, cut with `…` when there is no room. Tap them to open the card. **Words at the end of the line** chooses which problems get them: off, errors (the default), errors and warnings, or everything underlined.
- **Marks at the right edge** show, as far down as each problem is, where in a long file to scroll to. They are left out when the file fits the screen.
- **Fade unused code** draws code the server says is never used in faded colors, and **Strike through deprecated names** draws a line through deprecated names.
- **Underline** chooses which kinds are marked: errors only, errors and warnings, plus information (the default), or everything.

**Tap a wavy line** to open a card next to it with the reason. A reason longer than three lines is cut, and **More** opens all of it, with any related places and a link to the server's page about the problem; **Less** closes it again. The card never takes the keyboard away, and it goes away when you type, scroll, or tap the text somewhere else, or with **Close**. Under the words are buttons: the server's first quick fix (filled), **More fixes (2)** when there are others (the number is how many others), **Copy**, **Docs** when the server has a page about the problem, **All problems** when the file has other problems besides these and **Ask the assistant** when the optional [Assistant](../04-online-tools/02-assistant.md) is enabled. A tap just beside a short problem counts as a tap on it (**Easy taps**).

Two or more problems in the same place are shown as several cards in the same popup.

### Information about a name

**Double tap a name** to open what the server knows about it: its type, and its documentation as formatted text. The buttons are **Definition**, **References** and **Copy**. **What opens it** chooses between a tap on a problem only, a tap on a problem or a double tap on a name (the default), a tap on a problem or on any name, and nothing. A mouse or a pen that rests on a name opens it after **Mouse or pen rest**, 600 milliseconds unless you change it.

### Quick fixes

When a card for a problem opens, the editor asks the server for fixes and puts the first under the words. Tap it, and the change is made in one step that **Undo** takes back. Fixes that add a line elsewhere in the file, such as an import, are one step too. **⋮ > Quick fix…** lists the fixes and refactorings at the cursor or in the selection. **⋮ > More language server actions…** has **Organize imports** and **Fix all problems** for the whole file.

### Signature help

When you type the opening bracket of a call, or a comma in it, the signature floats above the line with the parameter you are on in bold. When the server has several ways to call the function, the card says which one it shows. **Follow the parameter** keeps it up to date as you type, and the card goes away at the closing bracket.

### Suggestions

While you type, the server's suggestions are put in the completion list ahead of the words found in your files. A character that the server names, such as `.`, brings the list up at once. The list shows what each suggestion is, with a one-letter mark and a note such as its type. With **Match letters anywhere** `gEBI` finds `getElementById`. A suggestion that needs an import adds the import line in the same undo step (**Add imports**). The settings give the most suggestions and how many rows are in view. See [Word completion](../01-basics/02-using-the-editor.md#word-completion) and its settings.

### The other uses of a name

When the cursor rests on a name, the other places in the file where it is used are given a soft background (**Highlight other uses**).

### Semantic colors

The built-in colors only look at the words, so a class and a variable called the same way look the same. A server knows which is which, and **Semantic colors** lets it color the names it understands, on top of the built-in colors. The colors are the ones of your **Syntax colors** (see [Appearance](../05-the-app/03-appearance.md#syntax-colors)), so a theme change or your own colors apply to them too:

- Classes, interfaces, enums, namespaces and type parameters get the **Type** color.
- Functions, methods and decorators get the **Function** color.
- Properties get the **Property or key** color, and enum members and read-only values get the **Constant** color.
- Variables and parameters that can change get the ordinary text color.
- A name the server says is deprecated gets a line through it, unless **Strike through deprecated names** is off.

Keywords, strings, numbers and comments keep the color the built-in highlighter gave them, so those never change color when the server's answer arrives. While you type, the colors move with the text and do not jump; the server is asked again a moment after you stop. A file is asked about when it is shown and when the server finishes reading the project. A text longer than 60,000 characters is asked about a screenful at a time, if the server can do that, and one longer than **Biggest file** (300,000 characters unless you change it; 100,000 and 1,000,000 are presets) gets no semantic colors at all. An error, a slow server or a server with nothing to say leaves the colors as they were. Your text is never changed. With **Syntax highlighting** off, the text keeps one color and these are not drawn either.

Semantic colors are on by default, and only for servers that can do them. Switch them off for all servers with **Semantic colors** under **Settings > Tools > Language servers > Editing**, or for one server with **Semantic colors** on that server's page.

### Inlay hints

A server knows things the text does not say: the type of `let count = 1`, or which parameter a literal argument fills in `connect("host", 80)`. **Inlay hints** writes these faintly at the end of the line they belong to, in smaller letters on a soft background:

- A type is written with the name it belongs to: `count: number`. A return type, which follows no name, starts with an arrow: `→ string`.
- A parameter name is written with the start of its argument: `host: "host"`, `port: 80`.
- A chip longer than 36 characters is cut with `…`. When a line has more hints than fit, the rest become one chip such as `+3`; tap it to pick one from a list.

The hints are drawn after the line rather than put between the letters, so your text, the cursor, the selection, folds, find and undo are never touched, and a hint cannot be copied or saved by accident. While you type, the hints after your change move with the text; the ones your change touched go, and the server is asked again a moment after you stop. A line you are typing on shows no hints while the cursor stays on it (**Hide hints and lenses on the line you type on**), so nothing moves under your typing. The words of an error at the end of a line start after the hints.

**Tap a hint** to open a card with its full words, in a fixed-width font, and the server's explanation when it has one. The buttons are only the ones that fit:

- **Go to type** or **Go to** opens the place the hint leads to, such as the declaration of a type or a parameter. It shows when the server says where.
- **Write into text** puts the hint into your code (`: string` after the name) as one change you can undo. It shows when the server offers the change and the file is not read-only. If you typed since the hints were asked for, it asks you to try again in a moment instead of changing anything.
- **Copy** copies the words.

Some servers send the explanation and the place only when you tap; the card fills in when the answer arrives.

Servers such as the TypeScript and Go ones send no hints until they are told to, so the app tells them. For TypeScript and JavaScript you get the types of variables, parameters, properties and return values, enum values, and parameter names for literal arguments only, which keeps a phone screen readable. To get every parameter name, add `{"preferences": {"includeInlayParameterNameHints": "all"}}` to that server's **Initialization options** on its page; what you type there wins over the app's choice. This works for the TypeScript language server; VTSLS and TypeScript 7 take their hint settings from the app. For Go you get variable types, parameter names, constant values and the type parameters of calls, without the names and types of composite literals (they fill a line). The Lua and Luau servers get parameter names and types in the same spirit. Other servers that can give hints send them without being asked.

A text longer than 30,000 characters is asked about a screenful at a time, and one longer than **Biggest file for hints** (100,000 characters unless you change it; 50,000 and 300,000 are presets) gets no hints at all. An error, a slow server or a server with nothing to say leaves the hints as they were.

Inlay hints are on by default, and only for servers that can do them. **Which hints** chooses **Types and parameter names**, **Types only** or **Parameter names only**. Switch hints off for all servers with **Inlay hints** under **Settings > Tools > Language servers > Editing**, for one server with **Inlay hints** on that server's page, or for now with **Hide inlay hints** in **⋮ > More language server actions…**.

### Code lens

A server can leave small lines of words by a declaration: `3 references` by a function, `2 implementations` by an interface, or `Run test` by a test. **Code lens** writes them at the end of the line they belong to, after the inlay hints, in smaller underlined letters. Tap one:

- A lens that lists places, such as `3 references`, opens the list of those places, with a filter box when it is long; tap a place to go there. With a single place it goes there at once.
- A lens that runs something, such as `Run test`, asks the server that gave it to run it. A message says `Running: Run test` and then `Done: Run test` or the reason the server gives. If the server asks for changes to your open files while it works, they are made as for a quick fix.
- When a line has more lenses than fit, the rest become one chip such as `+2`; tap it to pick one from a list.

Like the hints, lenses are drawn after the line and not put in the text, so your text, the cursor, the selection, folds, find and undo are never touched. While you type, the lenses after your change move with the text; the ones your change touched go, and the servers are asked again a moment after you stop. Until the new answer comes, a lens shows its old words fainter and cannot be tapped. A line you are typing on shows no lenses while the cursor stays on it (**Hide hints and lenses on the line you type on**), and the words of an error at the end of a line start after the lenses. Every server of the file that can give lenses is asked, and what they list is joined.

Many servers send a lens with no words and fill them in only for the lens that is asked about, because a count such as `3 references` takes a search of the project. The app asks for the lenses on and around the screen a few at a time, and for more as you scroll, so a count may appear a moment after the line is on screen. A lens the server cannot fill in is left out.

For TypeScript and JavaScript the app tells the server to send references and implementations, on classes, interfaces, methods and properties but not on every function, which would fill a phone screen. Other servers that give lenses send them without being asked.

A file longer than **Biggest file for code lens** (200,000 characters unless you change it; 100,000 and 500,000 are presets) gets no lenses. An error, a slow server or a server with nothing to say leaves the lenses as they were.

Code lens is on by default, and only for servers that can do it. **Which lenses** chooses **References and commands**, **References and implementations only** or **Commands only**. Switch code lens off for all servers with **Code lens** under **Settings > Tools > Language servers > Editing**, for one server with **Code lens** on that server's page, or for now with **Hide code lens** in **More language server actions…**.

### Symbols in the project

**⋮ > Symbols in the project…** finds a class, function, constant or other named thing in any file of the project, not only in the file on screen. It shows when a server of the file can do it.

1. Tap the entry. A box opens with the keyboard up.
2. Type part of a name. A moment after you stop typing, the servers are asked, and the best fits are listed with what each is (`class`, `method`, `constant`…), what it is in, and its file and line. The list you see stays until the next answer comes, so it does not blink. The search key on the keyboard asks at once.
3. Tap a symbol. The file opens with the cursor on the name; a file that is not open is opened for you, if it can be reached.

The servers do the searching, in their own way (some match the start of a name, some match letters in order), so the first words are not wasted: type `User` or `usr` or `User.save`. The last word is the name looked for, and words before it, separated by a space or a dot, name where it is: `User.save` lists `save` in `User` first, and `api main` lists `main` in the files under `api` first. Those words only move a symbol up the list and never take one away.

Every running server of the project is asked, the ones of the file first and then any other, such as a CSS server beside a TypeScript one, and what they find is joined; a symbol that two servers both list is shown once. The list is in the order of how well the name fits (the same name first, then names that begin with what you typed, then names that contain it), then symbols that are not deprecated, then types before functions before variables and fields, then those in the file you are editing. A deprecated name has a line through it. The words under the box say how many were found, `Nothing found` or why there is no answer. A server that has not read the project yet says so; try again in a moment.

Nothing is listed until you type something. **Symbols in the project** under **Settings > Tools > Language servers > Editing** chooses **Everything** (the default) or **Types and functions only**, which leaves out variables, constants and fields. **Most symbols listed** is 100 unless you change it (30 and 300 are presets); the best fits are kept. Nothing in your text is changed. Switch the search off for one server with **Definitions, references and symbols** on that server's page.

### Call and type hierarchy

Two trees that answer "who uses this?" and "what is this made of?", from **⋮ > More language server actions…**:

- **Call hierarchy** with the cursor on the name of a function or method. **Callers** lists what calls it, and **Calls** lists what it calls.
- **Type hierarchy** with the cursor on the name of a class or interface. **Parents** lists what it extends or implements, and **Children** lists what extends or implements it.

Each entry shows only when a server of the file can do it. Not every server can: the TypeScript language server gives the call hierarchy but not the type hierarchy, and a server that cannot is simply not asked.

1. Put the cursor on the name and tap the entry. If the server finds more than one thing there, you choose first. If it finds nothing, a message says to put the cursor on the name of a function (call hierarchy) or of a class or an interface (type hierarchy).
2. A tree opens with the thing you chose at the top. Tap a name to open what is below it; the server is asked the first time, and `…` shows while it works. Tap again to close it, which keeps what was opened.
3. Tap **Open** at the end of a line to go to that name in the code. The tree closes.
4. Tap **Callers** and **Calls** (or **Parents** and **Children**) above the tree to read it the other way. Each way keeps what you opened in it.

The mark before a name says what a tap does: `▸` opens it, `▾` is open, `•` has nothing below it, `…` is being asked, `!` failed (the line says why; tap to ask again), `↻` is the same function or class as one above it, so it is shown but not opened again, and `⋯` is as far down as the tree goes. A line also says what the name is, where it is (its file and line) and, for a caller or a call that happens in several places, how many (`3 calls`). Names that are deprecated have a line through them.

The tree never grows without end. A name that comes back (a function that calls itself, or two that call each other) stops where it repeats. **Deepest hierarchy level** is 8 unless you change it (4 and 12 are presets); a name that far down is shown but not opened. **Most entries under one name** is 100 unless you change it (30 and 300 are presets); a name with more below it lists the first ones and a line counts the rest. Nothing in your text is changed.

Switch it off for all servers with **Call and type hierarchy** under **Settings > Tools > Language servers > Editing**, or for one server with **Call and type hierarchy** on that server's page.

### Expand selection

The **Expand selection** key (see [Using the editor](../01-basics/02-using-the-editor.md#writing-code)) knows the word, the line, brackets and tags. A server knows more: an expression, a call with its arguments, a statement, a block. When one can say so, its steps are taken among the others, and each press goes to the smallest one that is bigger than what is selected. **SHFT** goes back through them like through any other step.

A moment after the cursor rests with nothing selected, the first server of the file that can do it is asked for the stretches around the cursor, so the key is answered at once and never waits. If the server has not answered yet, has nothing, or you edited the text since, the key takes its own steps as it always did. Nothing in your text is changed. A file longer than 1,000,000 characters gets no steps from a server.

Switch it off for all servers with **Smarter expand selection** under **Settings > Tools > Language servers > Editing**, or for one server with **Smarter expand selection** on that server's page.

### Folding blocks

The editor finds the blocks that can be folded by brackets and indentation (see [Using the editor](../01-basics/02-using-the-editor.md#navigation)). A server knows more of them: a function in a language without brackets, an `if` that ends where the language says, the elements of an HTML page, a long comment, the imports at the top. When one can say so, its blocks are added to the others, and where both have a block starting on the same line the server's is used. The **Fld** key, the arrows next to the line numbers, **Fld-** and **Fld+** work on them like on any other block. Nothing in your text is changed.

As the protocol says, the first line of a block stays on show and the lines after it are hidden up to the line the server gives, so a closing bracket or tag the server leaves out stays on show too. A block still hides at least **Minimum hidden lines** lines (see **Settings > Tools > Code editor > Navigation**). The server is asked a moment after you stop typing, and the blocks it gave move with your typing until it answers again. A server that has none, cannot do it, is slow or fails leaves the editor with its own blocks, and nothing is shown as a failure. A file that is too big to fold (over 200,000 characters, or with a very long line) is not asked about.

Switch it off for all servers with **Folding from servers** under **Settings > Tools > Language servers > Editing**, or for one server with **Folding blocks** on that server's page.

### Breadcrumbs

The status bar names what holds the cursor, such as `Foo › run` for a function in a class. Without a server the editor finds it from the indentation of the lines (see [Using the editor](../01-basics/02-using-the-editor.md#navigation)). When a server of the file gives an outline, the names come from it instead, so they are right for languages and layouts that indentation cannot read. A variable inside a function is left out of the path, unless it holds other things, such as a function kept in a constant.

Tap the names in the status bar, or choose **⋮ > Breadcrumbs…**, to open **Where you are**: a row for each name, the outermost first. Tap one to see the others at its level, with the one that holds the cursor marked **▸**, and tap a name there to go to it. When the path is one name long, the list of its neighbours opens at once. A long list has a filter box.

The server is asked a moment after you stop typing. Until it answers, the names move with your typing, so the path does not jump. A server that has no outline, cannot give one, is slow or fails leaves the status bar with its own path, and nothing is shown as a failure. A file of more than 200,000 characters has no path from a server.

Switch it off for all servers with **Breadcrumbs from servers** under **Settings > Tools > Language servers > Editing**. It uses the outline, so the switch **Definitions, references and symbols** on a server's page decides whether that server is asked. Whether the status bar shows a path at all is **Show the current scope** under **Settings > Tools > Code editor > Bars and chrome**.

### Links in the text

A server can tell which stretches of your text are links: the path in an `import` or `require`, a `src` or `href` in a page, a file named in a style sheet, an address in a comment. They are drawn with a faint dotted line under them, and nothing in your text is changed.

Tap a link to open a card that says where it leads, as a **File** (its path, and its line when the address has one) or a **Web link**. **Open** goes there: a file opens in the editor at its line, a page opens in the browser. **Copy** copies the path or the address. A link of another kind, such as a command, has **Copy** only. Some servers only say where a link leads when asked for the one you tapped, so the card fills in a moment after it opens. A tap beside a link puts the cursor there as always, and a problem on the same text opens its own card first. A plain `http://` or `https://` address is left to the editor, which opens it with a second tap when clickable links are on (see [Using the editor](../01-basics/02-using-the-editor.md#writing-code)).

Every server of the file is asked, a moment after you stop typing, and what they find is put together. Until a server answers again, the lines move with your typing, so they do not jump. A server that has no links, cannot give them, is slow or fails changes nothing on screen, and nothing is shown as a failure. A file of more than 200,000 characters gets no links.

Switch it off for all servers with **Links from servers** under **Settings > Tools > Language servers > Editing**, and the lines alone with **Underline links** (the links can still be tapped). For one server, use **Links in the text** on that server's page.

### Servers of this file

More than one server can serve a file, such as a language server and a linter, and what you get is what they can do together. To see who does what, choose **⋮ > More language server actions… > Servers of this file**. That entry is there once a server of the file is working; before that, or when none could start, the words in the status bar and their card say what is wrong (see [The status bar](#the-status-bar)). The card has a block for each server, in order of preference, including one that is still starting, waiting or did not start while another works: its name and what it is doing (running, starting, waiting for a free place, stopped, or did not start and why), then **Can**, what it said it can do when it started, and **Switched off on its page**, what it can do but you switched off on that server's page. A server that is not running has no list yet. A remote server has one block and no switches. **Can** names a thing when the server said it can do it, so a server may be listed with less than you expect: that is the server, not a switch. **Settings** on the card opens **Language servers**. The card only reads; nothing is changed by opening it.

### Format on save

**Format on save** (under **Settings > Tools > Language servers > Editing**, off unless you switch it on) lets the server format the file when you save it yourself (not on autosave). A server that does not answer within a few seconds is left out and the file is saved as it is.

### The ⋮ menu

When the language of the file on screen has a server working, the **⋮** menu holds the entries the server can do:

- **Go to definition** opens the place where the name under the cursor is defined, in the same file or another one, and puts the cursor there. When there are several places you pick one. A file that is not open is opened for you, if it can be reached.
- **Find references** lists every place the name is used. A long list has a filter box.
- **Quick fix…** and **Show information** are the same as the card above, for the cursor.
- **Rename symbol** asks for a new name and changes every place the server finds, in one step. Places in other open files are changed too, and those files are marked as unsaved. Files that are not open are not changed, and the message says how many were left out; open them and rename again. If you type in the file while the server works, nothing is changed and you can try again.
- **Format document** lets the server tidy the whole file. Only the part that changes is replaced, so your folds and bookmarks stay and one **Undo** takes it back.
- **Symbols in this file** lists the functions, classes and variables the server finds, indented by nesting, with a filter box.
- **Breadcrumbs…** lists what holds the cursor (see [Breadcrumbs](#breadcrumbs)). It shows when a server gave an outline and the cursor is inside something.
- **Symbols in the project…** searches for a name in every file of the project (see [Symbols in the project](#symbols-in-the-project)).
- **More language server actions…** has go to type definition, go to implementation, **Call hierarchy**, **Type hierarchy**, organize imports, fix all problems, format selection, **Hide inlay hints** or **Show inlay hints**, **Hide code lens** or **Show code lens**, previous problem, **Servers of this file** (see [Servers of this file](#servers-of-this-file)) and **Restart language server**.
  - The hints entry switches the hints beside the code (see [Inlay hints](#inlay-hints)) and the lens entry switches the lenses (see [Code lens](#code-lens)). They are the same switches as under **Settings**, and each shows only when a server can do it.
- **Next problem** goes to the next error or warning.
- **Problems (2 errors, 1 warning)** lists the problems of the file on screen, in the order they are in the text, and then those of every other open file, file by file with the worst first, along with problems from [Project tasks](../03-running-code/04-project-tasks.md). Only the kinds chosen by **Underline** are listed, up to 300, with a filter box. Tap one to go there; a problem in another file opens that file. It and **Next problem** show whenever there are problems, even when no server is working. When the optional [Assistant](../04-online-tools/02-assistant.md) is enabled, running **Assistant: fix a problem** from the [Command palette](./09-command-palette.md) opens this same list so you can pick a problem to ask about.
- **Reconnect language server** shows when the connection failed. The message about the failure is shown once.

Format, rename, organize imports, fix all problems and format selection are left out when the file is read-only. **Format selection** shows only while something is selected. An entry the server cannot do is not shown.

## Servers from plugins

A [plugin](../06-plugins/01-using-plugins.md) can bring a language server of its own. It is listed under **Settings > Tools > Language servers**, marked **From a plugin**, and works like the others once it is allowed: it starts when a file of its languages is on screen, and a running server appears on the [Processes](../05-the-app/07-processes.md) page.

A server of a plugin is a program that starts on this device, so it waits under **Waiting for you** on the plugin's page until you tap **Allow**, and the review screen shows its command line word for word. Switching the plugin off or removing it stops the server and takes it from the list.

## The choices

**Settings > Tools > Language servers** is in parts that open and close: **Servers on this phone**, **Errors and warnings**, **Tap popup**, **Suggestions and signatures**, **Editing** and **Running**, then **Remote servers** and **Advanced**. Every number has a few presets and **Custom…**. **Tallest popup** is the share of the screen the card may take, 45% unless you change it; **Lines before More** is 3; **Close by itself** is Never, because a reason is often longer to read than any timeout. **Show the whole reason at once** leaves out the **More** button, **Buttons** (with **Offer quick fixes** inside it) chooses whether the card has its buttons, and **Styled text** shows code and headings in the information about a name. Under **Editing**, **Semantic colors** and **Biggest file** are the choices for the colors above, and **Inlay hints**, **Which hints**, **Hide hints and lenses on the line you type on** and **Biggest file for hints** the choices for the hints, and **Code lens**, **Which lenses** and **Biggest file for code lens** the choices for the lenses, and **Symbols in the project** and **Most symbols listed** the choices for the project search, and **Call and type hierarchy**, **Deepest hierarchy level** and **Most entries under one name** the choices for the two hierarchies, **Smarter expand selection** the choice for the Expand selection key, and **Folding from servers** the choice for the folding blocks, and **Breadcrumbs from servers** the choice for the path in the status bar, and **Links from servers** and **Underline links** the choices for the links in the text. **Return to default** at the bottom puts these choices back; installed servers and remote addresses stay. Each server's own page has a **Return to default** button too, which puts back whether it is enabled, its startup timeout, its initialization options and its features; an installed program stays installed.

**Advanced** holds the waits and limits of the client: the longest file sent to a server (3,000,000 characters), how long it waits before sending changes, asking for signature help and looking for other uses, the longest wait for formatting, the connect timeout for TCP servers, how often idle servers are looked for, the most problem cards in a popup, the longest server list, and how many restarts are allowed after crashes within how long. **Return to default** puts these back too.

## Saving your choices

The choices for the servers on this phone, the limits and the remote addresses are part of [Import and export](../05-the-app/04-import-and-export.md), as the **Language servers** choices, and remote SSH server choices are under **Language servers on a server**. What is installed is not. In [Settings sync](../05-the-app/08-settings-sync.md), each server's **Initialization options** and custom SSH commands stay per-device so a shared sync file cannot change what commands run.

## Seeing and stopping the servers

Every server the app starts, and every install, is listed on the [Processes](../05-the-app/07-processes.md) page, where you can stop, restart or read the log of each.

## When it does not work

See [Language servers do not connect](../07-reference/04-troubleshooting.md#language-servers-do-not-connect).

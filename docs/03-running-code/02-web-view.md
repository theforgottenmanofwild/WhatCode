# The web view

The web view is a small browser inside WhatCode for your own work. It shows the pages of a folder on your phone and the pages that programs in the terminal serve, with JavaScript, page storage and a console where you can also run JavaScript in the page.

## Opening a page of a folder

Open an HTML or SVG file and tap **Run**. The page opens in the web view with its styles, scripts, images, fonts and other files, because WhatCode serves the folder for it on this phone while the screen is open.

- The folder served is the one opened in the sidebar when the page is inside it, or else the page's [project folder](./01-run.md#how-the-project-is-found). Links between pages of that folder work, and so do paths that start with `/`.
- A folder address with no `index.html` or `index.htm` shows a list of its files.
- Changes you save show after **↻** (reload).
- The page is served only to the web view, and only while it is open: other apps on the phone cannot read the folder through it, and **Open in browser** cannot open it.

A page that is not saved in a folder yet opens in the [preview](../01-basics/02-using-the-editor.md#running-and-previewing) instead.

## Programs that serve a page

Dev servers and web frameworks print an address when they are ready, such as `Local: http://localhost:5173/`. When the terminal shows one, a bar above it offers **Open in web view**. Addresses on this phone count: `localhost`, `127.0.0.1`, `0.0.0.0` and `[::]` (the last two are opened as `localhost`). The bar shows the newest address on the screen. **×** hides it until another address appears.

This is how programs with a window are supported: anything that shows its window as a web page, such as a Vite, React, Next.js, Django, Flask or PHP app, opens here. Programs that open a desktop window of their own (Tkinter, Qt, GTK, SDL and the like) are not shown; they need a desktop on the phone.

## Using it

- **×** at the top left closes the web view. **Back** goes back through the pages you opened, then closes it.
- The top bar shows the page's title and address, and a thin line under it shows the loading progress.
- **↻** reloads the page.
- **⋮** has:
  - **Console**, the messages the page logged, with a line to run JavaScript in the page.
  - **Open in browser**, the same address in your browser app (for a dev server).
  - **Copy address**.
  - **Back to the first page**.
- Links to pages on this phone stay in the web view. Links to other sites open in your browser app.
- Pinch to zoom.

If nothing answers at the address, for example because the dev server is still starting or has stopped, the web view says what went wrong and offers **Try again**. See [Run troubleshooting](./07-run-troubleshooting.md#the-web-view-shows-an-error) if a page stays blank or fails to load.

## The console

The page's `console.log`, `console.debug`, `console.warn` and `console.error` messages, and the errors the page runs into, are kept with the file and line they came from. When there are errors, a red **⚠** with their count appears in the top bar; tap it to open the console. **Clear** empties it, and **Back** or **×** hides it again. The text can be selected and copied.

### Running JavaScript

The line at the bottom of the console runs what you type in the page, as the console of a browser does. Tap **Run** or the send key of the keyboard.

- An expression shows its value: `document.title`, `2 + 2`, `[1, 2, 3].map(n => n * 2)`. A statement such as `for (...) { ... }` just runs.
- A name you make with `let`, `const` or `function` on one line is still there on the next, and so are the page's own variables and functions. Variables inside a function or a module script are out of reach, as in a browser.
- **await** works at the top of a line, and a promise is waited for: the console says it is waiting, then shows what the promise ended with, or the error if it failed. A promise that does not settle in 30 seconds is given up on.
- An object, an array, a map, a set or an error shows as one line, with an arrow in front when it has something inside. **Tap the row** to open it and see its entries, and tap again to close it. Objects inside open the same way. An error opens to show its stack.
- A getter on an object is not run, so showing a result cannot change the page. Very big objects are cut at a depth and a width, with a note of how many entries are left out, and an object that contains itself says so instead of going on for ever.
- A line that fails shows the error in red. These errors are not counted by the **⚠** in the top bar, which counts what the page itself ran into.
- **Copy result** copies the newest result in full, with every entry open.
- Reloading the page starts it afresh: the names you made are gone, though the lines you typed are still in the console.

### Going back through lines

**▲** brings back the line before, and **▼** the line after, as the up and down keys do in a terminal. A swipe up or down on the text field does the same. The line you were typing comes back after the newest one. A line you type again moves to the end instead of being listed twice, and the last 50 are kept.

The lines are kept only while the web view is open, unless you turn on **Settings > Tools > Code editor > Preview and web view > Remember web view console lines**. Then they are saved on the phone for next time, and turning it off erases them. They are not part of a settings backup, because a line can hold a password or a token.

## Compared with the preview

The [preview](../01-basics/02-using-the-editor.md#running-and-previewing) shows the text in the editor, saved or not, and is made for reading: Markdown is drawn as a document, and JavaScript in HTML is off unless **Settings > Tools > Code editor > Preview and web view > Run JavaScript in HTML preview** is on. The web view shows saved files from their folder, with everything a page needs, as a browser would.

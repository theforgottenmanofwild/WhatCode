# The web view

The web view is a small browser inside WhatCode for your own work. It shows the pages of a folder on your phone and the pages that programs in the terminal serve, with JavaScript, page storage and a console.

## Opening a page of a folder

Open an HTML or SVG file and tap **Run**. The page opens in the web view with its styles, scripts, images, fonts and other files, because WhatCode serves the folder for it on this phone while the screen is open.

- The folder served is the one opened in the sidebar when the page is inside it, or else the page's [project folder](./01-run.md#how-the-project-is-found). Links between pages of that folder work, and so do paths that start with `/`.
- A folder address with no `index.html` shows a list of its files.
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
  - **Console**, the messages the page logged.
  - **Open in browser**, the same address in your browser app (for a dev server).
  - **Copy address**.
  - **Back to the first page**.
- Links to pages on this phone stay in the web view. Links to other sites open in your browser app.
- Pinch to zoom.

If nothing answers at the address, for example because the dev server is still starting or has stopped, the web view says what went wrong and offers **Try again**.

## The console

The page's `console.log`, `console.warn` and `console.error` messages, and the errors the page runs into, are kept with the file and line they came from. When there are errors, a red **⚠** with their count appears in the top bar; tap it to open the console. **Clear** empties it, and **Back** or **×** hides it again. The text can be selected and copied.

## Compared with the preview

The [preview](../01-basics/02-using-the-editor.md#running-and-previewing) shows the text in the editor, saved or not, and is made for reading: Markdown is drawn as a document, and JavaScript in HTML is off unless **Settings > Tools > Code editor > Tabs > JavaScript in HTML preview** is on. The web view shows saved files from their folder, with everything a page needs, as a browser would.

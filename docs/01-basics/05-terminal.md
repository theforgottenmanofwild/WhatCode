# Terminal

The terminal is a real shell inside WhatCode. By default it uses a **built-in Alpine Linux environment** right inside the app (no external Termux app required), so you get a working shell out of the box. If you prefer Termux, you can switch to **Termux** in **Settings > Tools > Terminal**.

## Setting it up

A box asks **Do you want a terminal in WhatCode?** once, after the first start, when the file explorer is already showing. Tap **Yes** to set it up now, **Not now** to be asked again at the next start, or **Never ask again**. The answer is kept in **Settings > Tools > Terminal**, and **Terminal** in the menu always works later and starts the same setup.

- **Built-in (Alpine Linux) — default:** On first launch, WhatCode downloads and extracts the Alpine Linux minirootfs for your device's architecture into the app's private storage and starts the bundled `wcterm` server directly.
- **Termux (optional):** If you switch **Terminal backend** to **Termux** in **Settings > Tools > Terminal**, WhatCode guides you through installing Termux, granting **Run commands in Termux environment**, allowing external apps (`allow-external-apps=true`), and starting `wcterm` inside Termux.

## Using it

The terminal is a screen and a quick panel.

- **The screen.** Open the menu, tap the **<** at the top of the strip on its left edge, then **Terminal**. Back returns to the screen you came from.
- **The sidebar.** In the editor, the **Run and terminal** panel of the sidebar opens the panel, the screen or a new tab, and runs the project's tools. See [Project tools](../03-running-code/03-project-tools.md).
- **The quick panel.** In the editor, the terminal button in the top bar (or **Ctrl+\`** on a hardware keyboard) shows a terminal under the text. Drag its top edge to change its height. The panel shows the same tab as the screen.
- **Tabs.** The bar above the terminal has a **+** to open a tab and a **×** on each tab to close it. A tab is named by what the shell says its title is. A new tab opens in the explorer's current folder, or in the folder of the open file when you start it from the editor; **Settings > Tools > Terminal** can open it in the project root or the environment's home folder instead.
- **Keys.** A row under the terminal holds **Esc**, **Tab**, **Ctrl**, **Alt**, the arrows and a few more keys, and scrolls sideways. **Ctrl** and **Alt** apply to the next key; tap twice to keep them on, a third time to release. Hardware keyboards work, with the usual Ctrl, Alt, function and arrow keys.
- **Text.** Touch and hold to select, then copy. Paste from the key row or the selection menu. Pinch to change the font size. Programs that ask for the mouse get taps and scrolls. Screen readers read the visible terminal rows (see [Accessibility](../07-reference/03-accessibility.md)).

## Running code

**Run** (▶) in the editor's top bar runs the open file or its project in the terminal, with a command you confirm once per project, in a tab of its own under the editor. When a program prints the address of a page it serves, such as `http://localhost:5173/`, a bar above the terminal offers **Open in web view**. See [Run](../03-running-code/01-run.md), [The web view](../03-running-code/02-web-view.md), [Installing languages](../03-running-code/06-installing-languages.md) and [Processes](../05-the-app/07-processes.md).

## Git

The editor's **Git** panel and its screens work natively inside WhatCode (using Eclipse JGit), so Git works immediately even without setting up the terminal or Termux. See [Git](./07-git.md).

## Staying connected

Switching between the terminal screen, the quick panel and the editor never closes a session or loses what it printed, and turning the phone is safe too. If the connection drops, a slim **Disconnected** bar appears with **Reconnect**, and WhatCode reconnects by itself, waiting a little longer after each try.

With **Keep running in the background** on (default on, under **Settings > Tools > Terminal > Sessions**), WhatCode keeps an ongoing foreground notification while terminal sessions, preview servers or long jobs run after you leave the app. The notification includes a **Stop keeping alive** button if you want to release it right away. On Android 13 and newer, turning this on asks for notification permission (`POST_NOTIFICATIONS`).

If Android stops WhatCode while terminal sessions, preview servers or jobs were running, the next launch shows a **Was stopped** dialog and offers a one-tap **Restart** when a server or run can be started again.

## Settings

**Settings > Tools > Terminal** holds every choice. Changes to the font size, scrollback, colors and mouse reach open tabs at once; the shell and the folder of new tabs apply to new tabs only.

- **Terminal** turns the whole feature on or off. Off hides **Terminal** in the menu and the editor's button, and stops the server. **Ask me again** appears after **Never ask again** and brings the question back.
- **Terminal backend** switches between **Built-in (Alpine Linux)** (default) and **Termux**.
- **Built-in environment / Termux status** shows the status of Alpine Linux and the bundled server (with **Install Alpine Linux** / **Reinstall Alpine Linux (ends open sessions)**, **Start**, **Stop (ends open sessions)** and **Restart (ends open sessions)**), or Termux checks and **Server** controls (including **Update (ends open sessions)**) when **Termux** is selected. If the server would not start, the last error is written here in plain words.
- **Environment check** (for the built-in Alpine Linux backend) opens **Settings > Tools > Terminal > Environment check**, with **Run quick check** (checks proot, `apk` and installing a small package), **Run full check** (also installs Node.js with `npm` and Python with `pip`) and **Copy result**. The latest result is also included automatically when you use **Share diagnostics** (see [Diagnostics](../05-the-app/09-diagnostics.md)). Language servers are installed and started in this environment; see [Language servers](../02-editing/07-language-servers.md).
- **Sessions** holds **Keep sessions after closing the app** (default 30 minutes / `1800` seconds, with presets for 5 minutes, 30 minutes, 2 hours, never, or a custom time in seconds where `0` never ends them), **Keep running in the background** (default on) and **Close all sessions**.
- **Shell and folder** chooses the environment's default shell or the path of another, and where a new tab opens.
- **Look** sets the font size, the lines of scrollback, the cursor (block, underline or bar, and whether it blinks) and the colors (like the editor, dark or light).
- **Input** turns the extra-keys row on or off and chooses its keys, mouse reporting, bracketed paste, haptic feedback and what the terminal bell does (nothing, vibrate or flash).
- **Quick panel** sets the height it opens with, and whether it opens again where you left it.
- **Run** says how many projects and files have a remembered run command, and **Forget the remembered commands** clears them, so Run asks again. See [Run](../03-running-code/01-run.md#changing-the-command).
- **Order of the keys** sets the order of the extra-keys row.
- **Advanced** sets the terminal font, the cursor blink interval (0 stops it), the length and strength of the visual bell, the offer to open local server addresses and how often it looks, held arrow keys (off), and the size of the extra keys.
- **Reset terminal settings** puts these choices back after asking. It does not touch Termux or the installed server.

The terminal settings are part of [Import and export](../05-the-app/04-import-and-export.md). For permissions and troubleshooting, see [Permissions and privacy](../07-reference/02-permissions-and-privacy.md) and [Troubleshooting](../07-reference/04-troubleshooting.md).

## What it does not do

There are no split panes. For remote shells, you can open an SSH session from [Remote files](./08-remote-files.md#ssh-shell). Programs that open a desktop window of their own (Tkinter, Qt, GTK and the like) are not shown; programs that show a web page are, in the [web view](../03-running-code/02-web-view.md#programs-that-serve-a-page).

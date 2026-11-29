# Terminal

The terminal is a real shell inside WhatCode. It runs in the Termux app, so programs behave as they do in Termux: prompts such as `Do you want to continue? [Y/n]` wait for your answer, and nano, vim, htop and git all work. Setting it up is optional, asks before every step and never starts on its own.

## Setting it up

A box asks **Do you want a terminal in WhatCode?** once, after the first start, when the file explorer is already showing. Tap **Yes** to set it up now, **Not now** to be asked again at the next start, or **Never ask again**. The answer is kept in **Settings > Tools > Terminal**, and **Terminal** in the menu always works later and starts the same setup.

The setup goes through these steps, and stops at the first one that needs you:

1. **Termux.** If the Termux app is not installed, WhatCode asks **Can WhatCode download the latest Termux for your phone from GitHub?** and downloads only after **Yes**. It picks the build for your phone's processor and refuses a file whose checksum does not match. A progress box shows the download, with **Hide** and **Cancel**. When it is done, tap **Install**; Android asks for the **Install unknown apps** permission if WhatCode does not have it yet. Open Termux once after installing it so it can finish its own setup. The Play Store build of Termux is outdated and will not work.
2. **Permission.** WhatCode asks for the **Run commands in Termux environment** permission the first time the terminal is used.
3. **The check.** WhatCode runs a harmless command in Termux. Only if that fails does it show help: Termux has to be told to accept commands from other apps. The box gives the one command to paste into Termux, **Copy command and open Termux**, and **Check again**.
4. **The server.** A small program, `wcterm`, is copied into Termux's own home (`~/.whatcode/bin`) from inside the app, without any storage permission, and started. A newer copy is installed only when the app ships a newer one.

## Using it

The terminal is a screen and a quick panel.

- **The screen.** Open the menu, tap the **<** at the top of the strip on its left edge, then **Terminal**. Back returns to the screen you came from.
- **The sidebar.** In the editor, the **Run and terminal** panel of the sidebar opens the panel, the screen or a new tab, and runs the project's tools. See [Project tools](../03-running-code/03-project-tools.md).
- **The quick panel.** In the editor, the terminal button in the top bar (or **Ctrl+\`** on a hardware keyboard) shows a terminal under the text. Drag its top edge to change its height. The panel shows the same tab as the screen.
- **Tabs.** The bar above the terminal has a **+** to open a tab and a **×** on each tab to close it. A tab is named by what the shell says its title is. A new tab opens in the explorer's current folder, or in the folder of the open file when you start it from the editor; **Settings > Tools > Terminal** can open it in the project root or Termux's home instead.
- **Keys.** A row under the terminal holds **Esc**, **Tab**, **Ctrl**, **Alt**, the arrows and a few more keys, and scrolls sideways. **Ctrl** and **Alt** apply to the next key; tap twice to keep them on, a third time to release. Hardware keyboards work, with the usual Ctrl, Alt, function and arrow keys.
- **Text.** Touch and hold to select, then copy. Paste from the key row or the selection menu. Pinch to change the font size. Programs that ask for the mouse get taps and scrolls.

## Running code

**Run** (▶) in the editor's top bar runs the open file or its project in the terminal, with a command you confirm once per project, in a tab of its own under the editor. When a program prints the address of a page it serves, such as `http://localhost:5173/`, a bar above the terminal offers **Open in web view**. See [Run](../03-running-code/01-run.md) and [The web view](../03-running-code/02-web-view.md).

## Git

The editor's **Git** panel and its screens use the same server and the same Termux, so there is nothing more to set up than **Connect to Termux** in the panel. See [Git](./07-git.md).

## Staying connected

Switching between the terminal screen, the quick panel and the editor never closes a session or loses what it printed, and turning the phone is safe too. Shells keep running in Termux while WhatCode is in the background. If the connection drops, a slim **Disconnected** bar appears with **Reconnect**, and WhatCode reconnects by itself, waiting a little longer after each try.

## Settings

**Settings > Tools > Terminal** holds every choice. Changes to the font size, scrollback, colors and mouse reach open tabs at once; the shell and the folder of new tabs apply to new tabs only.

- **Terminal** turns the whole feature on or off. Off hides **Terminal** in the menu and the editor's button, and stops the server. **Ask me again** appears after **Never ask again** and brings the question back.
- **Termux status** shows whether Termux is installed and which version, whether the permission is given, whether other apps may send it commands, and whether the server runs. Each row that fails has its fix beside it: **Download Termux**, **Grant permission**, **Show setup help**, **Open Termux**. **Check again** runs the checks again.
- **Server** shows the installed version beside the one the app ships, and has **Reinstall**, **Update**, **Start**, **Stop** and **Restart**. Anything that stops the server ends the open sessions. If the server would not start, the last error is written here in plain words.
- **Sessions** sets how long shells are kept after the app is closed (5 minutes, 30 minutes, 2 hours, never, or a number of seconds you type) and has **Close all sessions**.
- **Shell and folder** chooses Termux's own shell or the path of another, and where a new tab opens.
- **Look** sets the font size, the lines of scrollback, the cursor (block, underline or bar, and whether it blinks) and the colors (like the editor, dark or light).
- **Input** turns the extra-keys row on or off and chooses its keys, mouse reporting, bracketed paste, haptic feedback and what the terminal bell does (nothing, vibrate or flash).
- **Quick panel** sets the height it opens with, and whether it opens again where you left it.
- **Run** says how many projects and files have a remembered run command, and **Forget the remembered commands** clears them, so Run asks again. See [Run](../03-running-code/01-run.md#changing-the-command).
- **Reset terminal settings** puts these choices back after asking. It does not touch Termux or the installed server.

The terminal settings are part of **Import and export**.

## What it does not do

There are no split panes and no SSH. Programs that open a desktop window of their own (Tkinter, Qt, GTK and the like) are not shown; programs that show a web page are, in the [web view](../03-running-code/02-web-view.md#programs-that-serve-a-page). Termux is needed; WhatCode does not run a shell by itself.

# Permissions and privacy

What WhatCode asks Android for, why, and where your data goes. It asks for each permission only when the feature that needs it is first used, and the app works without the ones you decline.

## Permissions

| Permission | What for | When it is asked |
| --- | --- | --- |
| **All files access** (before Android 11, the storage permission) | The [file explorer](../01-basics/03-file-explorer.md) shows and manages the folders on the phone's storage. | The first time you open a folder that needs it, never when the app starts. The explorer still shows what it can reach if you say no. |
| **Internet** | Checks for and downloads updates, downloads Alpine Linux / Termux or language servers when asked, and connects to [Remote files](../01-basics/08-remote-files.md), remote language servers and pages in the [web view](../03-running-code/02-web-view.md). | Granted when the app is installed; nothing is downloaded or sent until you ask or use those features. |
| **Install unknown apps** | Installing a downloaded update, a downloaded Termux, or an `.apk` file you open. | The first time you tap **Install**. |
| **Run commands in Termux environment** | The [terminal](../01-basics/05-terminal.md) and [Run](../03-running-code/01-run.md) send commands to the Termux app. | The first time the terminal is used. |

WhatCode also lets Android show whether Termux is installed, so the terminal's setup can tell you what is missing. It has no permission for the camera, microphone, contacts, location or your phone number.

## What stays on the phone

- **Your files** are read and written only on the phone. The app has no account, sign-in or sync.
- **Your settings, snippets, key layouts and the list of open files** are kept in the app's own storage. **Settings > Import and export** writes them to a file only when you ask. See [Import and export](../04-the-app/04-import-and-export.md).
- **Run commands** you confirm are remembered on the phone, per project or file, until you forget them in **Settings > Tools > Terminal > Run**.
- **Terminal sessions** run on the phone, in the built-in Linux or in Termux. WhatCode talks to its small server, `wcterm`, over a connection that never leaves the phone (`127.0.0.1`), and the address includes a secret that other apps do not know. [Termux files](../01-basics/06-termux-files.md) uses the same connection to list, read, change and save files in Termux, and ends it when you leave the screen, once any save still running is done. When a folder of Termux is the editor's folder, the sidebar uses it to list that folder, and the folder's path is remembered on the phone. Everything it changes is limited to what the Termux user itself may change, and deleting from it goes to a `.WhatCodeTrash` folder in Termux's home folder unless you choose **Delete**. [Git](../01-basics/07-git.md) runs natively inside WhatCode (via Eclipse JGit) for folders on phone storage, and uses `wcterm` only for folders the app cannot open directly (such as Termux's private storage). A user name or password that a remote asks for is not kept by WhatCode unless you turn on **Remember logins** in the Git screen's settings.

## What goes over the network

- **GitHub, for updates.** The updater reads the newest release from `api.github.com` and downloads the APK from GitHub's servers. It sends no personal data and no identifier beyond what any web request includes, such as your IP address. See [Updating the app](../04-the-app/02-updating.md#privacy).
- **GitHub, for Termux.** If you say **Yes** to downloading Termux, WhatCode looks up the latest release of Termux on GitHub and downloads the build for your phone's processor, and refuses a file whose checksum does not match.
- **Installing a language server.** When you tap **Install**, **Update** or **Remove** on a server's page, the terminal server runs the installer in the built-in Linux or in Termux, and the installer downloads the server from its package source: the package mirror of Alpine or Termux, the npm registry, the Python package index or a GitHub release. It sends no personal data beyond what any download includes, such as your IP address. Nothing is installed or downloaded until you ask.
- **Language servers on this phone.** A server you installed runs on the phone and gets the text of your open files and your edits through pipes that never leave the phone. Whether it sends anything over the network is up to that server's own program.
- **Remote language servers, only if you switch them on.** For a language you switch on and give an address in **Settings > Language servers**, the text of its open files and your edits are sent to the address you typed, over a plain TCP connection that is **not encrypted**. Nothing is sent for a language that is switched off. See [Language servers](../02-editing/07-language-servers.md).
- **Servers you connect to, only when you use Remote files or an SSH shell.** [Remote files](../01-basics/08-remote-files.md) connects to the addresses you saved. **FTP is not encrypted**: the password and the files can be read by anyone on the network, and WhatCode warns you when you save one. **FTPS** and **SFTP/SSH** are encrypted, and WhatCode only talks to a server whose host key or certificate you trusted; if it changes, the connection is refused. Passwords and private keys are stored encrypted with the Android Keystore in the app's own storage, never shown again after saving, never written to a log, and **never part of a settings backup**. A password you choose to be asked for each time is kept only in memory. When a folder on a server is the editor's folder, the sidebar lists it over the same connection each time you open a folder in the tree, and the connection's name and the folder's path are remembered on the phone, with the paths of the server files that are open in tabs, but never a password or a key.
- **Web pages you run.** The [web view](../03-running-code/02-web-view.md) opens the pages of your folder and the dev servers of your phone. A page you wrote can, of course, load whatever you wrote it to load.
- **Lines you type in the web view console** run inside the page and go nowhere else. WhatCode keeps them in memory while the web view is open. Only if you turn on **Remember web view console lines** in **Settings > Tools > Code editor > Tabs** are they saved on the phone, in the app's own storage, and never in a settings backup. Turning the setting off erases them. Whatever a line does, such as a `fetch`, is done by the page like any of its own code.

Apart from remote language servers and plain FTP connections you chose, everything WhatCode itself sends is encrypted or uses `https`. Plain `http` is allowed only for addresses on the phone (`localhost` and `127.0.0.1`), which is what the web view needs for the pages Run serves and the dev servers you start. The app has no ads, no analytics and no tracking.

## Turning things off

- Turn off **Check for updates when the app opens** on the **Update App** page, and the app stops looking for updates by itself.
- Turn off **Terminal** in **Settings > Tools > Terminal**, and the terminal, its buttons and its server are gone; **Never ask again** stops the question at start.
- Do not grant **All files access**, and the explorer shows only what Android lets it reach.

# Assistant

Use an optional AI assistant with your own API key and any HTTPS OpenAI-compatible chat service to explain code, help fix problems and write commit messages. It is off by default, and nothing leaves your phone until you review the full message and tap **Send**.

## Turning it on

1. Open **Settings > Tools > Assistant** and switch on **Use the assistant**. While it is off, every assistant command and button stays hidden and nothing is sent.
2. Under **SERVICE**, set **Address** to an `https://` base URL such as `https://host/v1` (requests are sent to `/chat/completions`) and set **Model** to the name of the model you want to use.
3. Adjust **Most text sent** if needed. The default is `20,000` characters (range `1,000` to `200,000`, with presets at `5,000`, `20,000` and `60,000`). Longer selections and diffs are cut to fit, and the preview notes what was left out.
4. Under **KEY**, tap **Add a key** and enter your API key. You must set **Address** before saving a key.

A model name has no spaces and at most 100 characters. **Return to default** at the bottom of the page switches the assistant off and forgets the address, the model and **Most text sent**. A saved key is kept for the address it was typed for; **Remove the key** deletes it.

## What it can do

- **Explain selected code**: Select code in the editor and run **Assistant: explain the selection** from the [Command palette](../02-editing/09-command-palette.md). This prepares a request containing the file name and your selected code.
- **Help with a problem**: Tap **Ask the assistant** in a wavy-line popup card (see [Language servers](../02-editing/07-language-servers.md#errors-and-warnings)), or run **Assistant: fix a problem** from the [Command palette](../02-editing/09-command-palette.md) to pick an issue from the Problems list. This sends the file name, severity, origin, message, line and column, plus 25 lines before and after the problem.
- **Write a commit message**: Stage your changes and tap **Write message** in the [Git](../01-basics/07-git.md#the-git-panel) sidebar panel. This sends the staged diff from `git diff --cached`, packing smaller file diffs first so large files do not crowd out smaller ones. When the answer arrives, tap **Use as message** to strip code fences, surrounding quotes and commit trailers (such as `Co-authored-by:` or `Signed-off-by:`) and place the text into the commit box.

On any answer dialog, you can also tap **Copy** to copy the response or **Close** to dismiss it.

## Reviewing before anything is sent

Every assistant action first opens a scrollable preview showing the exact destination URL, the model name, any truncation or omitted-file notes and the full `system` and `user` messages. Nothing is sent over the network until you tap **Send**. You can tap **Cancel** on the preview or while waiting for a response.

## Privacy and backups

Your API key is encrypted in the Android Keystore (in `remote_private`) and locked to the exact host in **Address**; changing **Address** requires entering the key again so a different host never receives it. Requests go over HTTPS only without following redirects, and only the model name and the messages shown in the preview (with your key in the `Authorization` header) are sent. No telemetry or usage data is collected or sent.

The key is excluded from JSON exports ([Import and export](../05-the-app/04-import-and-export.md)), [Settings sync](../05-the-app/08-settings-sync.md) and Android backups. Only **Use the assistant**, **Address**, **Model** and **Most text sent** are included in settings exports and sync. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

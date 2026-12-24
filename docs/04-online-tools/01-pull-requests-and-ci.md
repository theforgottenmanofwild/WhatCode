# Pull requests and CI

Check commit CI status and view or create GitHub pull requests and GitLab merge requests directly from your repository. You supply your own token, and nothing is sent to either service until you turn it on.

## Turning it on and adding a token

1. Open **Settings > Tools > GitHub and GitLab** and switch on **Use GitHub and GitLab**. It is off by default, and while it is off nothing is sent to either service.
2. Under **GITLAB ADDRESS**, leave `gitlab.com` or tap it to enter the host name of a self-hosted GitLab server (such as `gitlab.example.org`). Changing the address requires typing the GitLab token again.
3. Add a token for the service you use:
   - **GitHub token**: Create a fine-grained token with **pull requests** (read and write), **contents**, **checks** and **commit statuses** (read). Tap **Add a token** and save it.
   - **GitLab token**: Create a personal access token with the `api` scope. Tap **Add a token** and save it.

Once a token is saved, **Replace the token** and **Remove the token** appear under that service.

## How tokens are kept

Tokens are encrypted in the Android Keystore (in `remote_private`) and locked to the exact host (`github.com` or your GitLab address), so changing the GitLab address cannot send an earlier token to a different server. Requests use HTTPS only and do not follow redirects.

Tokens are left out of [Import and export](../05-the-app/04-import-and-export.md), [Settings sync](../05-the-app/08-settings-sync.md) and Android backups. Only the **Use GitHub and GitLab** switch and the GitLab address are kept in settings exports and sync. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

**Return to default** at the bottom of the page switches GitHub and GitLab off and goes back to `gitlab.com`. Saved tokens are kept; **Remove the token** deletes one.

## Opening Pull requests and CI

Open the Git screen (see [Git](../01-basics/07-git.md#the-git-screen)) and tap **Pull requests & CI**, or run **Pull requests and CI** from the [Command palette](../02-editing/09-command-palette.md) while a folder is open.

WhatCode checks the repository's remotes—`origin` first, then any other remote—and matches HTTPS or SSH addresses on `github.com` or your configured GitLab host automatically.

## Checks on the current commit

Under **CI ON THE CURRENT COMMIT**, the screen shows the overall status (`passed`, `failed`, `running` or `skipped`) followed by each check:

| Mark | Meaning |
| --- | --- |
| `✓` | Passed |
| `✗` | Failed |
| `●` | Running |
| `–` | Skipped |

Tap any check row to open its CI page in your browser. If the current commit has not been pushed yet, the screen says so.

## Viewing and creating requests

Below the checks, **Pull requests** (GitHub) or **Merge requests** (GitLab) lists up to 50 of the newest open requests, marking draft requests with a `Draft ·` label.

- **View a request**: Tap any request to see its branch direction (`source → target`), author, CI checks and description. Tap **Open in browser** to view it on GitHub or GitLab, or **Copy link** to copy its URL.
- **Create a request**: Tap **New pull request…** (or **New merge request…**). WhatCode checks that a branch is checked out and pushed, warns you if you have unpushed local commits that will not be included and pre-fills **Title** and **Description** from your last commit message and **Merge into** from the repository's default branch. Edit the fields and tap **Create**.

Tap **Refresh** at the bottom to reload checks and open requests.

## What it does not do

Merging requests, reviewing or commenting on lines inline and editing existing requests stay on GitHub or GitLab in your browser.

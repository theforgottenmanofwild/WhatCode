# Finding and updating plugins

Plugins are found in the public plugin list, installed from a GitHub repository or a zip file, and kept up to date from the place they came from. Whichever way a plugin arrives, it goes through the same [review](./01-using-plugins.md#installing-a-plugin) before anything is installed.

## Searching the public list

The public list is kept in the [whatcode-plugins](https://github.com/theforgottenmanofwild/whatcode-plugins) repository on GitHub. You can search it in three places:

- The **Explore** tab of the Plugins screen (**Settings > Tools > Plugins**).
- The sidebar's **Find plugins** panel (the plugins icon on the strip).
- The [Plugins page](/plugins) of the website.

In the sidebar panel nothing is read until you press **Search** or **Browse the list**; the **Explore** tab lists the plugins as soon as you open it. Type at least two letters or digits. A word matches the start of a word in a plugin's name, description, author, tags or repository, several words must all match, and a search shows up to 30 plugins, best matches first. On the **Explore** tab, leave the field empty to see the list.

Each result shows the plugin's name, author and a short description. Tap one to see its versions and a summary of what it asks for, such as the permissions, the number of strong warnings and whether it is built on your phone from its source. A result marked **Not checked lately** could not be read at the last check, so what is shown may be out of date. The summary is only a summary: **Review and install** opens the full review, which lists every permission and warning. On the **Explore** tab, Back returns from a plugin's details to the list.

## Installing from GitHub

Give **Add plugin > From GitHub or a link** the address of a repository, written `github.com/owner/name`, `https://github.com/owner/name` or `owner/name`. The next screen looks for its versions and lists them, each marked **newest**, **pre-release**, **tag** (a tag with no release) or **installed**.

- Tap a version to download it and open its review. The newest full release is the usual choice.
- A repository with no releases or tags offers **The default branch**.
- Choosing a version older than the newest keeps the plugin on it until you say otherwise on its page (see [Updates](#updates)).
- A plugin is taken either from a release's zip file, or built on your phone from its source. The developer chooses which in `plugin.json`. A build runs a command in the terminal environment, which you see on the review screen before anything runs.

An address of a zip file works too: it is downloaded, and the review opens.

### Install links

The website's install button, and a link written `whatcode://plugin/install?repo=owner/name`, open WhatCode on the screen for that repository. A link can name only a repository, never a file to download, and it only opens the list of versions; you still go through the review.

## Updates

The app looks for newer versions of plugins that came from a GitHub repository:

- By itself, at most once a day, when the editor is opened. If nothing could be reached, it looks again in an hour.
- When you tap **Check for updates** on the **Installed** tab, or **Check for updates now** on a plugin's page.

What happens to a newer version depends on what it asks for:

- A version that asks for **nothing more** than the one you approved installs by itself, and the permissions you switched off stay off.
- A version that asks for **more** (a permission it did not have, a wider scope, a strict permission where it was slack, a newly risky one, or another command that would run a program) does not install. The old version goes on running, the plugin's card says **Update waits for you**, and its page offers **Review version** and **Skip version**. The review shows the whole list again, not only what is new.
- A plugin built from source never updates by itself, and neither does one whose developer turned **autoUpdate** off. They say **Update available**, and the page offers **Get** and **Skip**.
- A plugin installed from a zip file, or loaded from a folder, is updated by installing a newer file.

If GitHub's request limit is used up, the plugins not yet looked at wait in a queue that survives closing the app, and are looked at again once the limit is lifted, when the editor is next opened or by itself if it stays open.

### Staying on a version and going back

On a plugin's page, under **Versions**:

- **Stay on this version** stops any look for a newer one while it is on.
- **All versions** opens the repository's list of versions to install from.
- **Go back to** an older version appears for the last five versions kept on the device. Each goes through the review again, and the version you leave stays on the device.

## On the website

The [Plugins page](/plugins) lists the public plugins with search, popular tags you can tap to filter by, a plugin's details and a summary of what it asks for, and an install button that opens the review in the app.

A plugin's page has four tabs, the same pages as in the app:

- **Readme**: the plugin's `README.md`. Pictures and HTML in it are not shown, and a long readme is cut; the page then links to the full text on GitHub.
- **Changelog**: the plugin's `CHANGELOG.md`, or its GitHub release notes when it has no such file.
- **Contributors**: the people who committed to the plugin's repository, most commits first, bots left out.
- **Versions**: its releases and tags, newest first.

The site is rebuilt every six hours and copies all of this from the plugin list and from each plugin's repository when it is built, so a new plugin, or a change to a readme, appears there within about six hours. The app reads the list and the repositories itself and is not behind.

## What goes over the network

To find and install plugins WhatCode talks to GitHub only: `raw.githubusercontent.com` for the public list, and `api.github.com` and GitHub's download servers for repositories, versions, readmes and release files. Nothing about you is sent beyond what any web request includes. A zip address you type is downloaded from where it points, over `https` only. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

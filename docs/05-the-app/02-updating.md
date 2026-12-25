# Updating the app

WhatCode can find, download and install its own updates. It never downloads anything until you say so.

## How it works

The app knows whether it is a **stable** or a **nightly** build and looks at that channel unless you choose another (see [Release channels](./01-release-channels.md)).

- Every time the app opens, it checks GitHub for a newer build. If it finds one, it opens a full-screen **Update available** page showing the new version and its release notes (what was added, improved and fixed; links in the notes can be tapped). Choose **Later** and it shows the page again the next time the app opens. If another dialog is open when the update is found, the page waits and opens once that dialog is closed. If you come back to the app after being away for more than ten minutes (by default), it checks again.
- Open **Settings** (in the file explorer's menu, or the **⋮** menu at the top right of the editor), then tap **Update App** under **About App**. The page shows the installed version and what was found, and has **Check now** to check whenever you like, and **View update** to reopen the update page. The editor's **⋮** turns blue and the entry reads **Settings ●** (in the explorer's menu too) when an update is found, or one is downloaded and waiting to be installed; **Update App** gets the same dot.
- You can turn the automatic check off with **Check for updates when the app opens** on the **Update App** page. **Check now** always works.
- **About**, also under **About App** in Settings, opens the release notes of the version you have installed, with buttons for the project's GitHub page, its releases, the website, the docs and the Discord server. The GitHub and website buttons only appear if their pages can be reached; the Discord button is always there.
- The release notes of every stable version are also listed on the website's [Changelog](/changelog) page.

**Return to default** at the bottom of **Settings > Update App** switches **Check for updates when the app opens** back on and puts the **Advanced** choices back. A downloaded update is kept.

Under **Advanced**, **Release channel** chooses the builds that are offered: the installed one, **Stable** or **Nightly**. **Check again after being away** sets the ten minutes above.

## Installing an update

1. Tap **Download** on the update page. A progress bar shows the download, and **Cancel** stops it. Leaving the page also stops it. The file is checked against the build's SHA-256 checksum. Each release has an APK for every processor type as well as a universal one, and the app downloads the one that matches your phone, which is smaller. If a release has none for your phone, it takes the universal APK.
2. Tap **Install**. The first time, Android asks you to allow this app to install updates: tap **Open settings**, turn on **Allow from this source**, go back and tap **Install** again.
3. Confirm in Android's installer. When it finishes, open the app again.

## If the install is cancelled

The downloaded file is **kept until the update is confirmed**, meaning the new version is installed and running. So if you back out of Android's installer by accident, nothing is lost. Open **Settings > Update App** (or let the app show the update page the next time it opens) and you will see the downloaded version with these buttons:

- **Install** starts the installer again from the file already on your phone, with no new download.
- **Delete** removes the file if you no longer want it. You can download it again later.

Once the new version is installed, the app deletes the downloaded file by itself, and says so the next time you open it.

## If the install fails

**Update App** shows what Android reported. The most common cause is a different signing key: an update must be signed with the same key as the installed app. If you installed a build that someone else compiled, uninstall it and install an official APK from the [download page](/download). See [Troubleshooting](../07-reference/04-troubleshooting.md#the-update-does-not-install).

## Privacy

The updater only talks to GitHub: `api.github.com` to find the newest release (or, if GitHub's request limit is used up, the public release feed on `github.com`, which has no release notes and no per-processor asset list, so it downloads the universal APK: `WhatCode.apk` or `WhatCode-nightly.apk`), and GitHub's download servers to fetch the APK. It sends no personal data and no identifier beyond what any web request includes, such as your IP address. The downloaded APK lives in the app's private storage, which other apps cannot read. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

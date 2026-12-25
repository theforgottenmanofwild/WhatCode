# Release channels

There are two kinds of build: **stable** for everyday use and **nightly** for trying the newest changes.

## Stable

A stable build is published by hand when the maintainers consider it ready. It has a version number such as `0.2.0`, release notes and stays available after newer versions appear. Choose stable if you just want the editor to work.

## Nightly

A nightly build is made automatically from every change to the main branch, so it contains the newest features and fixes but has had no manual testing. There is always exactly one nightly build, and each new one replaces the last. Its version looks like `0.0.1-nightly.57`, where the last number counts the changes made so far.

Despite the name, nightlies are not made on a timer. Expect one within a few minutes of each change.

## Which should I use?

| | Stable | Nightly |
| --- | --- | --- |
| Updated | When a maintainer publishes | After every change |
| Tested by hand | Yes | No |
| Old versions kept | Yes | No, only the latest |
| Best for | Everyday use | Trying fixes, reporting bugs |

## Which file to download

Every release, stable or nightly, carries a **universal** APK that installs on any phone, and one APK for each processor type: `arm64-v8a` (most phones made in recent years), `armeabi-v7a`, `x86_64` and `x86`. The universal one is the safe choice. The others are smaller, and the in-app updater picks the one for your phone by itself. Each file has a checksum file (`.apk.sha256`) beside it, in the format `sha256sum` reads. See [Updating the app](./02-updating.md).

## Switching and updating

The in-app updater looks at the channel your build came from, so a stable app is offered stable releases and a nightly app is offered nightly builds (see [Updating the app](./02-updating.md)). To change channel, choose **Release channel** under **Advanced** on **Settings > Update App**, or install the other APK by hand. A nightly app set to **Stable** is only offered a release with a higher version number.

Both channels use the same app ID, so installing one replaces the other. Android only accepts an update with a higher build number, and a nightly build always has a higher number than the stable release before it. That means you can install a nightly over stable at any time, but going from nightly back to stable needs one extra step: uninstall the app, then install the stable APK. Your files are unaffected, because the app never copies them. See [Troubleshooting](../07-reference/04-troubleshooting.md#a-nightly-build-did-not-replace-my-stable-one) if a stable build will not replace a nightly one.

Both channels must be signed with the same key. If an update fails with "App not installed", the signing key has changed; uninstall and install again.

## Checking a download

Each build has a SHA-256 checksum on the download page. To verify on a computer, run `sha256sum WhatCode.apk` and compare the result.

# Git

Git in WhatCode is a panel in the editor's sidebar and a few screens behind it, for the folder you have open. It runs the real `git` in Termux, over the same local connection as the [terminal](./05-terminal.md), so it behaves exactly as git does in a shell, and anything you do in the terminal shows up here too.

## Setting it up

Open the sidebar in the editor and tap the **Git** icon, below **Run and terminal**. The panel walks you through what is missing, one step at a time:

1. **A folder.** Git works on the files of the opened folder, so the panel has an **Open a folder** button until one is open. The folder has to be one that Termux can see; if it cannot, the panel says so.
2. **Connect to Termux.** The panel needs the terminal's server. **Connect to Termux** turns the terminal on, runs its [setup](./05-terminal.md#setting-it-up) if something is missing and starts the server, so there is no trip to Settings. After an app update the panel may offer **Update the server**, which starts the server again and stops programs running in terminal tabs.
3. **Install git.** If git is not in Termux yet, **Install git** installs it, and shows what the package manager prints while it works. **Install git and OpenSSH** adds OpenSSH, which is only needed for remotes whose address starts with `git@` or `ssh://`. If the install fails, the panel says why, and **Check again** tries once more.

Nothing here runs by itself: every step waits for you to tap it.

## The Git panel

For a folder that is not a repository yet, the panel offers **Create repository** and **Clone**. A clone needs an empty folder, shows its progress, and asks for a user name and password when the remote wants them.

For a repository, the panel shows the current branch, with **Fetch**, **Pull** and **Push**, and under them:

- **Commit.** Write a message and tap **Commit**. **Amend** replaces the last commit, and an empty message keeps the old one. **Sign-off** adds a `Signed-off-by` line. **Commit all** commits every change to tracked files after asking.
- **The lists.** Changes are grouped as **Staged**, **Changes**, **Untracked** and, during a merge, **Conflicts**. Tap a file to see its differences, or use its row's buttons to **Stage**, **Unstage**, **Discard** (after asking, because discarded changes cannot be brought back) or **Delete**. **Stage all** and **Unstage all** are at the top of each list. The row menu also has **Open the file**, **History of this file**, **Add to .gitignore** and **Copy the path**.
- **Stash.** **Stash changes** puts the changes aside, new files included, and cleans the folder.
- **More.** Branches, tags, stashes, remotes, the reflog, history and settings open the [Git screen](#the-git-screen).
- **Merge, rebase and cherry-pick.** When one of them stops, a bar at the top says which, with **Continue**, **Skip** where git has it, and **Abort**. **Settle the conflicts first, and stage those files** reminds you what is left.

**Pull with** chooses how other commits come in: **Merge (default)**, **Rebase** or **Fast-forward only**. **Push** can also push with tags, and **Force push** uses a lease, so it refuses to overwrite commits you have not seen. It asks first.

## The Git screen

**History** and the other tabs open a screen of their own, with a tab bar across the top:

- **History** draws the commit graph. Search the messages, filter by author, or show all branches. Tap a commit to see its details and changes, copy its hash, start a branch at it, check it out, reset the branch to it or open a file's history.
- **Branches** lists local and remote branches. Create, rename, delete, check out, and delete a branch on the remote too.
- **Stashes** lists them with **Apply**, **Pop**, **Branch from stash** and delete. **Apply (keep the stash)** leaves the stash where it is.
- **Tags** creates, pushes and deletes tags. A message makes an annotated tag. Deleting only touches this repository unless you also choose to remove the tag from the remote.
- **Remotes** adds, renames, removes and changes the address of remotes, and **Test the connection** asks the server whether the address answers.
- **Reflog** lists where HEAD has been, so a lost commit can be found and checked out again.
- **Settings** holds the name and e-mail used on commits, the new-repository branch name, whether pull rebases, whether logins are remembered, and line endings. These are git's own global settings in Termux, and an empty field removes the setting.

## Differences

Tap a changed file, or a commit's file, to open its differences. A diff shows the changes in blocks (hunks), with the changed words marked inside a line.

- **Lines under each other, or side by side.** Side by side suits a wide screen. The default follows the screen's width.
- **Ignore whitespace** and **Lines of context** change how much is shown.
- **Stage** and **Unstage** work on a whole file or on one hunk, and **Discard** on a hunk asks first. Open the **Menu** for **Copy the patch**, **Blame**, **History of this file** and **Open the file**, which jumps to the line in the editor.
- Binary files, renamed files with no change and mode-only changes say so instead of showing text.
- **Restore** brings a file back from a commit.

## Settling conflicts

A file with conflict blocks opens in **Resolve conflicts**. Each block shows **Ours** and **Theirs**, and the common ancestor when you ask for it. Choose **Keep ours**, **Keep theirs**, **Both** or **Both, theirs first** for each block, or **All ours** and **All theirs** for the whole file. A file that one side deleted offers **Keep** or **Delete it**. **Start over** brings the blocks back. When no blocks are left, **Mark as resolved** stages the file. Files that are too large, or are not text, can only keep one side; open them in the editor to settle them by hand.

## In the editor

With the terminal on, the editor marks lines that differ from the last commit with a thin bar beside the line number: **Added**, **Changed** or **Removed** since the last commit. Tap a bar to see the old lines, with **Revert** to put them back and **Whole file** to see the full differences. The bars follow your typing and read again after a save, a commit or a checkout. **Compare with HEAD** in the **⋮** menu shows the open file, saved or not, against the last commit. Turn the bars off with **Editor change bars** in the Git screen's **Settings**.

## Settings and backup

The choices that belong to WhatCode, which are how pull works, the lines of context, ignoring whitespace, the diff layout and the change bars, are part of [Import and export](../04-the-app/04-import-and-export.md).

## What it does not do

Git needs Termux, so there is nothing to see without it. There is no SSH key setup, no pull requests and no submodule screen; the terminal is the way for anything these screens do not cover.

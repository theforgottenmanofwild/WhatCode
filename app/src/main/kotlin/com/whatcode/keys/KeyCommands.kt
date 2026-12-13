package com.whatcode.keys

/**
 * What the command palette needs to know about the key rows' actions: their hardware shortcuts, which built-in keys
 * are not commands of their own, and the actions that have a shortcut but no key. No Android here (unit tested).
 */
object KeyCommands {

    /** Modifiers and cursor keys, and the keys whose action the ⋮ menu already lists. */
    val NOT_COMMANDS = setOf(
        "shift", "ctrl", "alt", "tab", "esc", "up", "down", "left", "right",
        "save", "preview", "run", "readonly", "diff",
    )

    /** The hardware shortcut of the built-in keys that have one. */
    val SHORTCUTS = mapOf(
        "find" to "Ctrl+F", "undo" to "Ctrl+Z", "redo" to "Ctrl+Y", "copydown" to "Ctrl+D", "comment" to "Ctrl+/",
        "goto" to "Ctrl+G", "symbol" to "Ctrl+O", "bookmark" to "Ctrl+B", "nextmark" to "Ctrl+N",
        "prevmark" to "Ctrl+Shift+N", "back" to "Ctrl+-", "forward" to "Ctrl+Shift+-", "foldall" to "Ctrl+9",
        "unfoldall" to "Ctrl+0", "delline" to "Ctrl+K", "match" to "Ctrl+M", "expand" to "Ctrl+E", "wrap" to "Ctrl+T",
        "guides" to "Ctrl+Shift+G", "ruler" to "Ctrl+Q", "tools" to "Ctrl+P", "snip" to "Ctrl+.",
        "complete" to "Ctrl+Space", "mnext" to "Ctrl+Shift+D", "mall" to "Ctrl+Shift+L", "uppercase" to "Ctrl+U",
        "lowercase" to "Ctrl+Shift+U", "sortlines" to "Ctrl+R", "sortdown" to "Ctrl+Shift+R",
        "transpose" to "Ctrl+I", "formatjson" to "Ctrl+Shift+J",
    )

    /** An action run as its shortcut, Ctrl with [key], and Shift when [shift]. */
    class Extra(val id: String, val title: String, val key: Char, val shift: Boolean, val label: String)

    val EXTRA = listOf(
        Extra("selectall", "Select all", 'a', false, "Ctrl+A"),
        Extra("copy", "Copy", 'c', false, "Ctrl+C"),
        Extra("cut", "Cut", 'x', false, "Ctrl+X"),
        Extra("paste", "Paste", 'v', false, "Ctrl+V"),
        Extra("selectlines", "Select line", 'l', false, "Ctrl+L"),
        Extra("joinlines", "Join lines", 'j', false, "Ctrl+J"),
        Extra("linebelow", "Insert line below", '\n', false, "Ctrl+Enter"),
        Extra("lineabove", "Insert line above", '\n', true, "Ctrl+Shift+Enter"),
        Extra("indent", "Indent lines", ']', false, "Ctrl+]"),
        Extra("outdent", "Outdent lines", '[', false, "Ctrl+["),
        Extra("foldhere", "Fold at cursor", '{', false, "Ctrl+Shift+["),
        Extra("unfoldhere", "Unfold at cursor", '}', false, "Ctrl+Shift+]"),
        Extra("shrink", "Shrink selection", 'e', true, "Ctrl+Shift+E"),
        Extra("unwrap", "Remove surrounding tag", 't', true, "Ctrl+Shift+T"),
        Extra("nexttab", "Next tab", '\t', false, "Ctrl+Tab"),
        Extra("prevtab", "Previous tab", '\t', true, "Ctrl+Shift+Tab"),
    )
}

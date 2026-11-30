package com.whatcode.editor.snippets

/**
 * Where the cursor goes after Tab expands an HTML, XML or JSX abbreviation. [key] is what is saved in the settings.
 * In CSS the cursor always goes to the empty value of a property, so this does not change it.
 */
enum class AbbreviationCursor(val key: String, val label: String) {
    /** After everything that was written, so typing goes on from there. */
    END("end", "At the end of what it writes"),

    /** In the first empty attribute or element; Tab goes to the next one and then to the end. */
    STOPS("stops", "In the first empty place, Tab goes to the next");

    companion object {
        /** The choice saved as [key], or [END] for a key that is not one. */
        fun fromKey(key: String?): AbbreviationCursor = entries.firstOrNull { it.key == key } ?: END
    }
}

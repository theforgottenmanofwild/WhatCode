package com.whatcode.plugins.ui

/** The plugin a surface belongs to, with the name people know it by. */
class PluginRef(val id: String, val name: String)

/** A panel in the sidebar, drawn by the app. */
class PluginPanel(val id: String, val title: String, val icon: String, val document: UiDocument)

/** A screen of its own: drawn by the app from [document], or a page of the plugin's own in a sandboxed web view ([page]). */
class PluginScreen(val id: String, val title: String, val document: UiDocument?, val page: String?)

/** A button in the row of keys above the keyboard. Tapping it tells the plugin [action]. */
class PluginKey(val id: String, val label: String, val icon: String?, val description: String, val action: String)

/** An item in the status bar. [action] is told to the plugin when it is tapped. */
class PluginStatusItem(val id: String, val text: String, val tooltip: String, val tone: Tone, val action: String?, val priority: Int)

/** A surface and the plugin that made it. */
class Surface<T>(val plugin: PluginRef, val item: T)

/** What the glue of the app does when a plugin asks for something that has to happen on the screen. */
interface SurfaceSink {
    /** Opens the screen [screen] of [plugin]. */
    fun open(plugin: String, screen: String)

    /** Hands [data] to the page of the screen, if it is open. False when it is not. */
    fun toPage(plugin: String, screen: String, data: Any?): Boolean
}

/**
 * What the running plugins have put on screen: panels, screens, key row buttons and status items. A plugin's call is
 * checked here (the shape, the sizes, how many it may have) and the glue of the app draws what is listed. Calls come
 * from the plugins' threads and reads from the screen's, so every method locks. Everything of a plugin goes when it
 * stops. No Android here (unit tested).
 */
class PluginSurfaces(private val changed: () -> Unit = {}) {

    private class Own(val ref: PluginRef) {
        val panels = LinkedHashMap<String, PluginPanel>()
        val screens = LinkedHashMap<String, PluginScreen>()
        val keys = LinkedHashMap<String, PluginKey>()
        val status = LinkedHashMap<String, PluginStatusItem>()
        val isEmpty get() = panels.isEmpty() && screens.isEmpty() && keys.isEmpty() && status.isEmpty()
    }

    private val plugins = LinkedHashMap<String, Own>()
    private var counter = 0L

    /** A number that is different after every change, for a view that wants to know whether it is up to date. */
    val version: Long @Synchronized get() = counter

    private val listeners = ArrayList<() -> Unit>()

    /** Set by the screen's glue; null when there is none, as in tests. */
    @Volatile
    var sink: SurfaceSink? = null

    /** [listener] is called, on whatever thread made the change, after each change. */
    @Synchronized
    fun listen(listener: () -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun unlisten(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun touched() {
        val toTell: List<() -> Unit>
        synchronized(this) {
            counter++
            toTell = listeners.toList()
        }
        changed()
        toTell.forEach { it() }
    }

    private fun own(plugin: PluginRef) = plugins.getOrPut(plugin.id) { Own(plugin) }

    // ------------------------------------------------------------------ panels

    /** Makes or replaces a panel from the call's [args]: `{ id, title, icon?, body }`. Returns what is wrong, or null. */
    fun setPanel(plugin: PluginRef, args: Any?): String? {
        val m = args as? Map<*, *> ?: return "It needs an object with an id, a title and a body."
        val panel = try {
            val id = id(m["id"])
            val title = UiParser.title(m["title"], "title")
            val icon = (m["icon"] as? String)?.lowercase() ?: "plugins"
            if (icon !in UiParser.ICONS) throw IllegalArgumentException("\"icon\": there is no icon called \"${icon.take(30)}\".")
            val parsed = UiParser.parse(m["body"])
            parsed.error?.let { return it }
            PluginPanel(id, title, icon, parsed.document!!)
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        synchronized(this) {
            val own = own(plugin)
            if (panel.id !in own.panels && own.panels.size >= MAX_PANELS) return "A plugin can have up to $MAX_PANELS panels."
            own.panels[panel.id] = panel
        }
        touched()
        return null
    }

    fun removePanel(plugin: PluginRef, id: String): Boolean = remove(plugin) { it.panels.remove(id) != null }

    @Synchronized
    fun panels(): List<Surface<PluginPanel>> = plugins.values.flatMap { o -> o.panels.values.map { Surface(o.ref, it) } }

    @Synchronized
    fun panel(plugin: String, id: String): PluginPanel? = plugins[plugin]?.panels?.get(id)

    // ------------------------------------------------------------------ screens

    /**
     * Makes or replaces a screen from [args]: `{ id, title, body }`, or `{ id, title, page }` for a page of the plugin's
     * own. Returns what is wrong, or null.
     */
    fun setScreen(plugin: PluginRef, args: Any?): String? {
        val m = args as? Map<*, *> ?: return "It needs an object with an id, a title and a body or a page."
        val screen = try {
            val id = id(m["id"])
            val title = UiParser.title(m["title"], "title")
            when {
                m["page"] != null && m["body"] != null -> return "Give a body or a page, not both."
                m["page"] != null -> {
                    val page = (m["page"] as? String)?.let { WebPagePolicy.pagePath(it) } ?: return "\"page\" must be the path of an .html file inside the plugin."
                    PluginScreen(id, title, null, page)
                }
                else -> {
                    val parsed = UiParser.parse(m["body"])
                    parsed.error?.let { return it }
                    PluginScreen(id, title, parsed.document!!, null)
                }
            }
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        synchronized(this) {
            val own = own(plugin)
            if (screen.id !in own.screens && own.screens.size >= MAX_SCREENS) return "A plugin can have up to $MAX_SCREENS screens."
            own.screens[screen.id] = screen
        }
        touched()
        return null
    }

    fun removeScreen(plugin: PluginRef, id: String): Boolean = remove(plugin) { it.screens.remove(id) != null }

    @Synchronized
    fun screen(plugin: String, id: String): PluginScreen? = plugins[plugin]?.screens?.get(id)

    @Synchronized
    fun pluginName(plugin: String): String? = plugins[plugin]?.ref?.name

    // ------------------------------------------------------------------ key row buttons

    /** Makes or replaces a key from [args]: `{ id, label?, icon?, description, action? }`. Returns what is wrong, or null. */
    fun setKey(plugin: PluginRef, args: Any?): String? {
        val m = args as? Map<*, *> ?: return "It needs an object with an id, a label or an icon, and a description."
        val key = try {
            val id = id(m["id"])
            val label = UiParser.title(m["label"] ?: "", "label", MAX_KEY_LABEL, required = false)
            val icon = (m["icon"] as? String)?.lowercase()
            if (icon != null && icon !in UiParser.ICONS) throw IllegalArgumentException("\"icon\": there is no icon called \"${icon.take(30)}\".")
            if (label.isEmpty() && icon == null) throw IllegalArgumentException("A key needs a \"label\" of up to $MAX_KEY_LABEL characters or an \"icon\".")
            val description = UiParser.title(m["description"], "description", 80)
            val action = (m["action"] as? String)?.let { actionName(it) } ?: id
            PluginKey(id, label, icon, description, action)
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        synchronized(this) {
            val own = own(plugin)
            if (key.id !in own.keys && own.keys.size >= MAX_KEYS) return "A plugin can have up to $MAX_KEYS keys."
            own.keys[key.id] = key
        }
        touched()
        return null
    }

    fun removeKey(plugin: PluginRef, id: String): Boolean = remove(plugin) { it.keys.remove(id) != null }

    @Synchronized
    fun keys(): List<Surface<PluginKey>> = plugins.values.flatMap { o -> o.keys.values.map { Surface(o.ref, it) } }

    // ------------------------------------------------------------------ status items

    /** Makes or replaces a status item from [args]: `{ id, text, tooltip?, tone?, action?, priority? }`. Returns what is wrong, or null. */
    fun setStatus(plugin: PluginRef, args: Any?): String? {
        val m = args as? Map<*, *> ?: return "It needs an object with an id and a text."
        val item = try {
            val id = id(m["id"])
            val text = UiParser.title(m["text"], "text", MAX_STATUS_TEXT)
            val tooltip = UiParser.title(m["tooltip"] ?: "", "tooltip", 120, required = false)
            val tone = Tone.of((m["tone"] ?: "default") as? String) ?: throw IllegalArgumentException("\"tone\" is default, muted, accent, danger or success.")
            val action = (m["action"] as? String)?.let { actionName(it) }
            val priority = when (val p = m["priority"]) {
                null -> 0
                is Number -> p.toDouble().takeIf { it == Math.floor(it) && it in -100.0..100.0 }?.toInt()
                else -> null
            } ?: throw IllegalArgumentException("\"priority\" is a whole number from -100 to 100.")
            PluginStatusItem(id, text, tooltip, tone, action, priority)
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        synchronized(this) {
            val own = own(plugin)
            if (item.id !in own.status && own.status.size >= MAX_STATUS) return "A plugin can have up to $MAX_STATUS status items."
            own.status[item.id] = item
        }
        touched()
        return null
    }

    fun removeStatus(plugin: PluginRef, id: String): Boolean = remove(plugin) { it.status.remove(id) != null }

    /** The status items in the order they are shown: the higher priority first, then in the order of the plugins. */
    @Synchronized
    fun statusItems(): List<Surface<PluginStatusItem>> =
        plugins.values.flatMap { o -> o.status.values.map { Surface(o.ref, it) } }.sortedByDescending { it.item.priority }

    // ------------------------------------------------------------------ asking the screen

    /** Asks for the screen to be opened. Returns what is wrong, or null. */
    fun requestOpen(plugin: String, id: String): String? {
        val screen = screen(plugin, id) ?: return "There is no screen with the id \"${id.take(40)}\"."
        val sink = sink ?: return "There is no screen to open it on."
        sink.open(plugin, screen.id)
        return null
    }

    /** Hands [data] to the page of a screen of [plugin]. Returns what is wrong, or null. */
    fun postToPage(plugin: String, id: String, data: Any?): String? {
        val screen = screen(plugin, id) ?: return "There is no screen with the id \"${id.take(40)}\"."
        if (screen.page == null) return "That screen is not a page of the plugin's own."
        val size = try {
            com.whatcode.lsp.Json.write(data).length
        } catch (e: Exception) {
            return "The data cannot be sent."
        }
        if (size > WebPagePolicy.MAX_MESSAGE_CHARS) return "The data is longer than ${WebPagePolicy.MAX_MESSAGE_CHARS} characters."
        val sink = sink ?: return "The page is not open."
        return if (sink.toPage(plugin, id, data)) null else "The page is not open."
    }

    /**
     * Takes away what a plugin may no longer show because a permission was switched off: [panels] covers panels and
     * screens drawn by the app, [pages] pages of the plugin's own, [keys] key row buttons, [status] status items.
     */
    fun keep(plugin: String, panels: Boolean, pages: Boolean, keys: Boolean, status: Boolean) {
        val changed = synchronized(this) {
            val own = plugins[plugin] ?: return
            var any = false
            if (!panels && own.panels.isNotEmpty()) { own.panels.clear(); any = true }
            if (own.screens.values.removeAll { s -> if (s.page != null) !(pages && panels) else !panels }) any = true
            if (!keys && own.keys.isNotEmpty()) { own.keys.clear(); any = true }
            if (!status && own.status.isNotEmpty()) { own.status.clear(); any = true }
            if (own.isEmpty) plugins.remove(plugin)
            any
        }
        if (changed) touched()
    }

    // ------------------------------------------------------------------ the end of a plugin

    /** The plugin stopped, was switched off or removed: everything it showed goes. */
    fun clear(plugin: String) {
        val had = synchronized(this) { plugins.remove(plugin) }
        if (had != null && !had.isEmpty) touched()
    }

    /** True when [action] of the key or item [id] of [plugin]'s [kind] is still on screen, so that a late tap is not passed on. */
    @Synchronized
    fun exists(plugin: String, kind: String, id: String): Boolean {
        val own = plugins[plugin] ?: return false
        return when (kind) {
            "panel" -> id in own.panels
            "screen" -> id in own.screens
            "key" -> id in own.keys
            "status" -> id in own.status
            else -> false
        }
    }

    private fun remove(plugin: PluginRef, block: (Own) -> Boolean): Boolean {
        val removed = synchronized(this) {
            val own = plugins[plugin.id] ?: return false
            val r = block(own)
            if (r && own.isEmpty) plugins.remove(plugin.id)
            r
        }
        if (removed) touched()
        return removed
    }

    private fun id(v: Any?): String {
        val s = (v as? String)?.trim() ?: throw IllegalArgumentException("\"id\" must be a short name of letters, digits and . _ : -")
        if (!ID.matches(s)) throw IllegalArgumentException("\"id\" must be a short name of letters, digits and . _ : -")
        return s
    }

    private fun actionName(s: String): String {
        val t = s.trim()
        if (!ID.matches(t)) throw IllegalArgumentException("\"action\" must be a short name of letters, digits and . _ : -")
        return t
    }

    companion object {
        const val MAX_PANELS = 8
        const val MAX_SCREENS = 8
        const val MAX_KEYS = 12
        const val MAX_STATUS = 8
        const val MAX_KEY_LABEL = 6
        const val MAX_STATUS_TEXT = 40

        private val ID = Regex("""[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}""")
    }
}

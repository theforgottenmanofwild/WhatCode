package com.whatcode.lsp

/**
 * One entry of a call hierarchy (a function, a method) or of a type hierarchy (a class, an interface): a named thing with
 * the place of its name. [line] and [character] are where the name begins. [raw] is the object as the server sent it,
 * which the server has to be handed back unchanged to say what calls it, what it calls, or what its parents and children
 * are (it may hold data only the server understands).
 */
class HierarchyItem(
    val name: String,
    val detail: String?,
    val kind: Int,
    val uri: String,
    val line: Int,
    val character: Int,
    val deprecated: Boolean = false,
    val raw: Map<String, Any?>? = null,
) {
    /** The client that sent it, so the same server is asked about it later (several servers may have answered). */
    @Volatile var owner: LspClient? = null

    /** Who it is: the same name at the same place is the same thing, whichever way it was reached (see [HierarchyNode.recursive]). */
    val identity: String get() = "$uri#$line:$character#$name"
}

/** A step from one entry to another: the entry reached and, for calls, how many places in the code make the call (0 when the server does not say, and for types). */
class HierarchyEdge(val item: HierarchyItem, val calls: Int = 0)

/** Which way a hierarchy is read: what calls a function or what it calls, the parents of a type or its children. */
enum class HierarchyWay(val label: String, val nothing: String) {
    CALLERS("Callers", "Nothing calls this."),
    CALLEES("Calls", "This calls nothing."),
    PARENTS("Parents", "No parents."),
    CHILDREN("Children", "No children."),
}

/**
 * One place in the tree being shown: an [item] and what is known of what lies below it. A node is [recursive] when an
 * entry above it is the same thing (a function that calls itself, or that is reached again through the ones it called):
 * such a node is shown but never opened, so the tree is finite however the code loops.
 */
class HierarchyNode(val item: HierarchyItem, val parent: HierarchyNode?, val calls: Int = 0) {

    enum class State { UNLOADED, LOADING, LOADED, FAILED }

    /** Levels below the first entry, which is level 0. */
    val depth: Int = if (parent == null) 0 else parent.depth + 1

    val recursive: Boolean = generateSequence(parent) { it.parent }.any { it.item.identity == item.identity }

    var state = State.UNLOADED
        internal set

    /** Why the server could not say, one line, when [state] is [State.FAILED]. */
    var failure: String? = null
        internal set

    var children: List<HierarchyNode> = emptyList()
        internal set

    /** How many more entries the server sent than are kept (see [HierarchyTree.maxChildren]). */
    var more = 0
        internal set

    var expanded = false
        internal set
}

/**
 * The tree that a hierarchy screen shows, kept as plain data so what it does is unit tested. It starts with one entry and
 * grows when a person opens an entry: [toggle] says whether the server has to be asked, [loaded] and [failed] take the
 * answer. There are two guards that keep it small however the code loops or branches: an entry that is the same as one
 * above it is not opened ([HierarchyNode.recursive]), and nothing is opened below [maxDepth] levels. An entry with more
 * than [maxChildren] below it keeps the first of them and says how many were left out.
 */
class HierarchyTree(root: HierarchyItem, val way: HierarchyWay, val maxDepth: Int, val maxChildren: Int) {

    val root = HierarchyNode(root, null).also { it.expanded = true }

    /** What a tap on a node asks for. */
    enum class Toggle { NOTHING, CHANGED, LOAD }

    /** True when the node may be opened: it is not a repeat of an entry above it and it is not [maxDepth] levels down. */
    fun canOpen(node: HierarchyNode): Boolean = !node.recursive && node.depth < maxDepth

    /** What happens when [node] is tapped: it is opened or closed, or the server has to be asked first (then the node is marked as loading). */
    fun toggle(node: HierarchyNode): Toggle {
        if (!canOpen(node)) return Toggle.NOTHING
        return when (node.state) {
            HierarchyNode.State.LOADING -> Toggle.NOTHING
            HierarchyNode.State.UNLOADED, HierarchyNode.State.FAILED -> {
                node.state = HierarchyNode.State.LOADING
                node.failure = null
                node.expanded = true
                Toggle.LOAD
            }
            HierarchyNode.State.LOADED -> {
                node.expanded = !node.expanded
                Toggle.CHANGED
            }
        }
    }

    /** Marks the root as being asked for; the screen does that once, when it opens. */
    fun start() {
        root.state = HierarchyNode.State.LOADING
    }

    /** Takes the server's answer for [node]: the first [maxChildren] entries become its children. */
    fun loaded(node: HierarchyNode, edges: List<HierarchyEdge>) {
        node.children = edges.take(maxChildren).map { HierarchyNode(it.item, node, it.calls) }
        node.more = maxOf(0, edges.size - maxChildren)
        node.state = HierarchyNode.State.LOADED
        node.expanded = true
    }

    /** Takes the failure of the request for [node]; a tap on it asks again. */
    fun failed(node: HierarchyNode, why: String) {
        node.failure = why
        node.state = HierarchyNode.State.FAILED
        node.expanded = true
    }

    /** One line of the screen: a node, or (with [more] above 0) the note under [node] that some of its entries are not listed. */
    class Row(val node: HierarchyNode, val more: Int = 0)

    /** The lines to show, from the top down: opened nodes list their children, and an entry with more below it than is kept says so. */
    fun rows(): List<Row> {
        val out = ArrayList<Row>()
        fun walk(n: HierarchyNode) {
            out.add(Row(n))
            if (!n.expanded) return
            if (n.state == HierarchyNode.State.LOADED) {
                for (c in n.children) walk(c)
                if (n.more > 0) out.add(Row(n, n.more))
            }
        }
        walk(root)
        return out
    }
}

/** The words written for a hierarchy: no Android here (unit tested). */
object Hierarchies {

    /** The most entries read from one answer; a server that lists a whole project below one name is cut. */
    const val MAX_READ = 1000

    const val DEFAULT_DEPTH = 8
    const val DEFAULT_MAX = 100

    /** How far a row is moved in for each level, and the most levels it is moved in for: a phone has no room for more. */
    const val INDENT_DP = 14
    const val MAX_INDENT_LEVELS = 6

    /** What stands before an entry's name: whether it is open, can be opened, repeats one above it or is too far down. */
    fun marker(tree: HierarchyTree, node: HierarchyNode): String = when {
        node.recursive -> "\u21BB"
        node.state == HierarchyNode.State.LOADING -> "\u2026"
        node.state == HierarchyNode.State.FAILED -> "!"
        !tree.canOpen(node) -> "\u22EF"
        node.state == HierarchyNode.State.LOADED && node.children.isEmpty() -> "\u2022"
        node.state == HierarchyNode.State.LOADED && node.expanded -> "\u25BE"
        else -> "\u25B8"
    }

    /** The first line of an entry: its name and what it is. */
    fun title(item: HierarchyItem): String = item.name + (WorkspaceSymbols.kindName(item.kind)?.let { "  \u00B7  $it" } ?: "")

    /**
     * The second line: what the server says about the entry (a signature, the folder), where its file is and the line,
     * and how many places make the call; for an entry that repeats one above it, or that cannot be opened, or that failed, what is the matter.
     */
    fun where(node: HierarchyNode, workspace: String?, maxDepth: Int): String {
        val item = node.item
        val file = WorkspaceSymbols.relativePath(item.uri, workspace) + ":${item.line + 1}"
        val parts = ArrayList<String>()
        item.detail?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it.lineSequence().first().take(MAX_DETAIL)) }
        parts.add(file)
        if (node.calls > 1) parts.add("${node.calls} calls")
        val note = when {
            node.recursive -> "already above, so not opened again"
            node.state == HierarchyNode.State.FAILED -> (node.failure ?: "No answer") + ". Tap to try again."
            node.depth >= maxDepth -> "$maxDepth levels is as far as it goes (Settings > Language servers > Editing)"
            else -> null
        }
        return parts.joinToString("  \u00B7  ") + (note?.let { "\n$it" } ?: "")
    }

    /** The line that tells how many entries are not listed. */
    fun moreNote(count: Int): String = "$count more not listed (Settings > Language servers > Editing)"

    private const val MAX_DETAIL = 80

    /** Why a request failed, in a few plain words for the line of the entry. */
    fun explain(e: Exception): String {
        val message = e.message.orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        return when {
            message?.contains("in time", ignoreCase = true) == true -> "The server took too long"
            message.isNullOrEmpty() -> "The server did not answer"
            else -> message.take(MAX_REASON)
        }
    }

    private const val MAX_REASON = 100

    /** What to tell a person when the cursor is not on a name that has a hierarchy. */
    fun nothingHere(types: Boolean): String =
        if (types) "No type hierarchy here. Put the cursor on the name of a class or an interface." else "No call hierarchy here. Put the cursor on the name of a function."
}

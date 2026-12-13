package com.whatcode.git

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.hosting.PullRequestsActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * The full screens of git: history (with the graph), branches, stashes, tags, remotes, the reflog, blame and the
 * settings. A strip of tabs switches between them; a commit opens over the tab and Back returns to it.
 */
class GitScreenActivity : Activity() {

    enum class Tab(val label: String) {
        HISTORY("History"), BRANCHES("Branches"), STASHES("Stashes"), TAGS("Tags"), REMOTES("Remotes"),
        REFLOG("Reflog"), SETTINGS("Settings"), BLAME("Blame"),
    }

    private lateinit var palette: AppTheme.Palette
    private lateinit var repo: GitRepo
    private lateinit var actions: GitActions
    private lateinit var tab: Tab
    private var path: String? = null
    private var rev: String? = null

    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var body: FrameLayout
    private lateinit var headerBar: LinearLayout
    private val tabViews = HashMap<Tab, TextView>()

    /** A commit's page is open over the tab: Back closes it. */
    private var detailOpen = false
    private var generation = 0

    // History filters.
    private var allBranches = true
    private var grep: String? = null
    private var author: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        val cwd = intent.getStringExtra(EXTRA_CWD)
        if (cwd == null) {
            finish()
            return
        }
        repo = GitRepo(cwd)
        actions = GitActions(this, repo) { refresh() }
        tab = runCatching { Tab.valueOf(intent.getStringExtra(EXTRA_TAB) ?: "HISTORY") }.getOrDefault(Tab.HISTORY)
        path = intent.getStringExtra(EXTRA_PATH)
        rev = intent.getStringExtra(EXTRA_REV)
        if (path != null || rev != null) allBranches = false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        root.addView(topBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(palette.rail)
        }
        tabStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabScroll.addView(tabStrip)
        for (t in Tab.values()) {
            if (t == Tab.BLAME) continue
            val v = TextView(this).apply {
                text = t.label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener { select(t) }
            }
            tabViews[t] = v
            tabStrip.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)))
        }
        tabStrip.addView(
            TextView(this).apply {
                text = "Pull requests & CI"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(palette.muted)
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener { PullRequestsActivity.open(this@GitScreenActivity, repo.cwd) }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)),
        )
        root.addView(tabScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        headerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        root.addView(headerBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        AppTheme.fitSystemBars(root)
        setContentView(root)
        repo.remotes { show() }
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun alive() = !isFinishing && !isDestroyed

    private fun topBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        bar.addView(Icons.button(this, Icon.CLOSE, "Close", palette.text) { onBackPressed() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleView = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleView = TextView(this).apply {
            setTextColor(palette.muted)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        col.addView(titleView)
        col.addView(subtitleView)
        bar.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        bar.addView(
            TextView(this).apply {
                text = "\u21BB"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = "Refresh"
                background = AppTheme.pressable(this@GitScreenActivity, palette.surface, palette.ripple, 12f)
                setOnClickListener { refresh() }
            },
            LinearLayout.LayoutParams(dp(42), dp(42)),
        )
        return bar
    }

    override fun onBackPressed() {
        if (detailOpen) {
            detailOpen = false
            show()
        } else {
            super.onBackPressed()
        }
    }

    private fun select(t: Tab) {
        if (t == tab && !detailOpen) return
        tab = t
        detailOpen = false
        if (t != Tab.HISTORY && t != Tab.BLAME) {
            path = null
            rev = null
        }
        show()
    }

    private fun refresh() {
        if (!alive()) return
        show()
    }

    /** Draws the tab that is selected. */
    private fun show() {
        if (!alive()) return
        generation++
        val mine = generation
        body.removeAllViews()
        headerBar.removeAllViews()
        headerBar.visibility = View.GONE
        for ((t, v) in tabViews) {
            val on = t == tab
            v.setTextColor(if (on) palette.text else palette.muted)
            v.setTypeface(Typeface.DEFAULT, if (on) Typeface.BOLD else Typeface.NORMAL)
            v.setBackgroundColor(if (on) palette.accentSoft else Color.TRANSPARENT)
        }
        tabScroll.visibility = if (tab == Tab.BLAME) View.GONE else View.VISIBLE
        titleView.text = if (tab == Tab.BLAME) "Blame" else "Git  \u00B7  " + tab.label
        subtitleView.text = path ?: repo.cwd
        when (tab) {
            Tab.HISTORY -> showHistory(mine)
            Tab.BRANCHES -> showBranches(mine)
            Tab.STASHES -> showStashes(mine)
            Tab.TAGS -> showTags(mine)
            Tab.REMOTES -> showRemotes(mine)
            Tab.REFLOG -> showReflog(mine)
            Tab.SETTINGS -> showSettings(mine)
            Tab.BLAME -> showBlame(mine)
        }
    }

    // ------------------------------------------------------------------ pieces

    private fun message(text: String) {
        body.removeAllViews()
        body.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(palette.muted)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(24), dp(24), dp(24))
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    private fun headerAction(label: String, tap: () -> Unit) {
        headerBar.visibility = View.VISIBLE
        headerBar.addView(
            GitUi.smallButton(this, palette, label, false, tap),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) },
        )
    }

    /** One line in a list: a title, an optional second line, an optional mark on the left and text on the right. */
    private class Row(
        val title: CharSequence,
        val subtitle: CharSequence? = null,
        val lead: String? = null,
        val leadColor: Int = 0,
        val trail: String? = null,
        val tap: (() -> Unit)? = null,
        val long: (() -> Unit)? = null,
    )

    private fun rowsList(rows: List<Row>): ListView {
        val list = ListView(this).apply {
            divider = null
            setBackgroundColor(palette.background)
        }
        list.adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int): Any = rows[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = rowView(rows[position])
        }
        list.setOnItemClickListener { _, _, i, _ -> rows[i].tap?.invoke() }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val l = rows[i].long ?: rows[i].tap
            l?.invoke()
            l != null
        }
        return list
    }

    private fun rowView(r: Row): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = AppTheme.pressable(this@GitScreenActivity, palette.background, palette.ripple, 0f)
        }
        if (r.lead != null) {
            row.addView(
                TextView(this).apply {
                    text = r.lead
                    setTextColor(r.leadColor)
                    textSize = 13f
                    setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = r.title
            setTextColor(palette.text)
            textSize = 14.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        if (r.subtitle != null) col.addView(TextView(this).apply {
            text = r.subtitle
            setTextColor(palette.muted)
            textSize = 11.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (r.lead != null) marginStart = dp(6) })
        if (r.trail != null) {
            row.addView(TextView(this).apply {
                text = r.trail
                setTextColor(palette.muted)
                textSize = 11f
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        return row
    }

    private fun <T> load(mine: Int, result: GitResult<T>, ok: (T) -> Unit) {
        if (mine != generation || !alive()) return
        when (result) {
            is GitResult.Failed -> message(result.failure.words())
            is GitResult.Ok -> ok(result.value)
        }
    }

    // ------------------------------------------------------------------ history

    private val commits = ArrayList<GitCommit>()
    private var rows: List<GraphRow> = emptyList()
    private var widest = 1
    private var historyList: ListView? = null
    private var moreToLoad = true
    private var loadingMore = false

    private fun showHistory(mine: Int) {
        commits.clear()
        rows = emptyList()
        moreToLoad = true
        loadingMore = false
        headerAction(if (allBranches && path == null && rev == null) "All branches" else "This branch") {
            allBranches = !allBranches
            if (allBranches) rev = null
            show()
        }
        headerAction("Search") {
            GitUi.ask(this, "Search the messages", listOf(Triple("Words in the message", grep.orEmpty(), false)), "Search") { v ->
                grep = v[0].trim().ifEmpty { null }
                show()
            }
        }
        headerAction("Author") {
            GitUi.ask(this, "Filter by author", listOf(Triple("Name or e-mail", author.orEmpty(), false)), "Filter") { v ->
                author = v[0].trim().ifEmpty { null }
                show()
            }
        }
        if (grep != null || author != null) headerAction("Clear") {
            grep = null
            author = null
            show()
        }
        val list = ListView(this).apply {
            divider = null
            setBackgroundColor(palette.background)
        }
        historyList = list
        val adapter = HistoryAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ -> rows.getOrNull(i)?.let { showCommit(it.commit) } }
        list.setOnItemLongClickListener { _, _, i, _ ->
            rows.getOrNull(i)?.let { r -> actions.commitMenu(r.commit) { showCommit(r.commit) } }
            true
        }
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {}
            override fun onScroll(view: AbsListView?, first: Int, visible: Int, total: Int) {
                if (total > 0 && first + visible >= total - 10) loadMore(mine)
            }
        })
        body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        loadMore(mine)
    }

    private fun loadMore(mine: Int) {
        if (loadingMore || !moreToLoad || mine != generation) return
        loadingMore = true
        val limit = 150
        val args = GitCommands.log(limit, commits.size, all = allBranches && rev == null, path = path, author = author, grep = grep, follow = path != null)
        // Showing one branch (or a file's history) starts from a name: the rev goes before the "--".
        val full = if (rev != null) {
            val at = args.indexOf("--").let { if (it < 0) args.size else it }
            args.subList(0, at) + listOf(rev!!) + args.subList(at, args.size)
        } else args
        val names = repo.remoteNames
        repo.query(full, parse = { GitParse.log(it, names) }) { r ->
            loadingMore = false
            if (mine != generation || !alive()) return@query
            when (r) {
                is GitResult.Failed -> if (commits.isEmpty()) message(r.failure.words().let { if (it.contains("does not have any commits")) "No commits yet." else it })
                is GitResult.Ok -> {
                    if (r.value.size < limit) moreToLoad = false
                    commits.addAll(r.value)
                    if (commits.isEmpty()) {
                        message(if (grep != null || author != null) "No commit matches." else "No commits yet.")
                    } else {
                        rows = if (path == null && grep == null && author == null) GitGraph.layout(commits) else commits.map { c ->
                            GraphRow(c, 0, 0, IntArray(0), IntArray(0), IntArray(0), IntArray(0))
                        }
                        widest = rows.maxOf { it.width }
                        (historyList?.adapter as? BaseAdapter)?.notifyDataSetChanged()
                    }
                }
            }
        }
    }

    private inner class HistoryAdapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            val maxLanes = widest.coerceIn(1, MAX_LANES)
            val laneW = minOf(dp(14), dp(MAX_LANES * 14) / maxLanes)
            val graphW = if (row.before.isEmpty() && row.after.isEmpty()) 0 else maxLanes * laneW + dp(4)
            val line = LinearLayout(this@GitScreenActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = AppTheme.pressable(this@GitScreenActivity, palette.background, palette.ripple, 0f)
            }
            if (graphW > 0) line.addView(GraphView(row, laneW), LinearLayout.LayoutParams(graphW, dp(56)))
            val col = LinearLayout(this@GitScreenActivity).apply { orientation = LinearLayout.VERTICAL }
            val c = row.commit
            col.addView(TextView(this@GitScreenActivity).apply {
                text = titleWithRefs(c)
                setTextColor(palette.text)
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(this@GitScreenActivity).apply {
                text = "${c.short}  \u00B7  ${c.author}  \u00B7  ${GitUi.ago(c.time)}"
                setTextColor(palette.muted)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            line.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (graphW > 0) dp(2) else dp(14)
                marginEnd = dp(10)
                topMargin = dp(4)
                bottomMargin = dp(4)
            })
            line.minimumHeight = dp(56)
            return line
        }
    }

    /** The subject with the branches and tags that point at the commit in front of it, in colour. */
    private fun titleWithRefs(c: GitCommit): CharSequence {
        val s = SpannableStringBuilder()
        for (r in c.refs) {
            val start = s.length
            s.append(if (r.kind == RefKind.TAG) "\u2691 " + r.name else r.name)
            val color = when {
                r.current -> GitUi.ADDED
                r.kind == RefKind.TAG -> GitUi.MODIFIED
                r.kind == RefKind.REMOTE -> GitUi.RENAMED
                else -> palette.accent
            }
            s.setSpan(ForegroundColorSpan(color), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            s.setSpan(StyleSpan(Typeface.BOLD), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            s.append("  ")
        }
        s.append(c.subject)
        return s
    }

    /** Draws the lanes of one row of the graph. */
    private inner class GraphView(private val row: GraphRow, private val laneW: Int) : View(this@GitScreenActivity) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private fun x(lane: Int) = (lane + 0.5f) * laneW
        private fun color(i: Int) = GitUi.LANES[i.coerceAtLeast(0) % GitUi.LANES.size]

        private fun link(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
            if (x1 == x2) {
                c.drawLine(x1, y1, x2, y2, stroke)
            } else {
                val mid = (y1 + y2) / 2
                val p = Path().apply {
                    moveTo(x1, y1)
                    cubicTo(x1, mid, x2, mid, x2, y2)
                }
                c.drawPath(p, stroke)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val mid = h / 2
            val colX = x(minOf(row.col, MAX_LANES - 1))
            for (i in row.before.indices) {
                if (i >= MAX_LANES || row.before[i] < 0) continue
                stroke.color = color(row.before[i])
                if (i in row.incoming) link(canvas, x(i), 0f, colX, mid) else canvas.drawLine(x(i), 0f, x(i), h, stroke)
            }
            for (j in row.outgoing) {
                val lane = minOf(j, MAX_LANES - 1)
                stroke.color = color(if (j < row.after.size && row.after[j] >= 0) row.after[j] else row.color)
                link(canvas, colX, mid, x(lane), h)
            }
            fill.color = color(row.color)
            if (row.commit.isMerge) {
                canvas.drawCircle(colX, mid, dp(5).toFloat(), fill)
                fill.color = palette.background
                canvas.drawCircle(colX, mid, dp(2).toFloat(), fill)
            } else {
                canvas.drawCircle(colX, mid, dp(4).toFloat(), fill)
            }
        }
    }

    // ------------------------------------------------------------------ one commit

    private fun showCommit(c: GitCommit) {
        detailOpen = true
        generation++
        val mine = generation
        body.removeAllViews()
        headerBar.removeAllViews()
        headerBar.visibility = View.GONE
        titleView.text = "Commit " + c.short
        message("Loading…")
        repo.show(c.hash) { r ->
            if (mine != generation || !alive()) return@show
            if (r is GitResult.Failed) return@show message(r.failure.words())
            val d = (r as GitResult.Ok).value
            body.removeAllViews()
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(24))
            }
            val text = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(8))
            }
            text.addView(TextView(this).apply {
                this.text = titleWithRefs(d.commit).let { if (d.commit.refs.isEmpty()) d.body.lineSequence().first() else it }
                setTextColor(palette.text)
                textSize = 16f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextIsSelectable(true)
            })
            val rest = d.body.lines().drop(1).joinToString("\n").trim()
            if (rest.isNotEmpty()) text.addView(TextView(this).apply {
                this.text = rest
                setTextColor(palette.text)
                textSize = 13.5f
                setTextIsSelectable(true)
                setPadding(0, dp(8), 0, 0)
            })
            text.addView(TextView(this).apply {
                this.text = "${d.commit.author} <${d.commit.email}>  \u00B7  ${GitUi.ago(d.commit.time)}\n" + d.commit.hash +
                    (if (d.commit.parents.isNotEmpty()) "\nparent " + d.commit.parents.joinToString(" ") { it.take(7) } else "")
                setTextColor(palette.muted)
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(0, dp(10), 0, 0)
            })
            col.addView(text)
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(14), dp(4), dp(14), dp(8))
            }
            bar.addView(GitUi.smallButton(this, palette, "Actions…", true) { actions.commitMenu(d.commit) })
            bar.addView(GitUi.smallButton(this, palette, "All changes") {
                GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.COMMIT, null, a = d.commit.hash)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            col.addView(bar)
            col.addView(TextView(this).apply {
                this.text = "${d.files.size} FILES CHANGED"
                setTextColor(palette.accent)
                textSize = 11f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 0.08f
                setPadding(dp(14), dp(8), dp(14), dp(4))
            })
            for (f in d.files) {
                col.addView(rowView(Row(
                    title = f.path.substringAfterLast('/'),
                    subtitle = (if (f.oldPath != null) f.oldPath.substringAfterLast('/') + " \u2192 " else "") + f.path.substringBeforeLast('/', ""),
                    lead = f.status.toString(), leadColor = GitUi.letterColor(f.status),
                    trail = if (f.added >= 0) "+${f.added}  \u2212${f.removed}" else if (f.added == -1 && f.removed == -1) null else null,
                )).also {
                    it.setOnClickListener { _ -> GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.COMMIT, f.path, a = d.commit.hash) }
                    it.setOnLongClickListener { _ ->
                        GitUi.choose(this, f.path.substringAfterLast('/'), listOf("Blame at this commit", "History of this file", "Copy the path")) { k ->
                            when (k) {
                                0 -> GitScreenActivity.open(this, repo.cwd, Tab.BLAME, path = f.path, rev = d.commit.hash)
                                1 -> GitScreenActivity.open(this, repo.cwd, Tab.HISTORY, path = f.path)
                                else -> GitUi.copy(this, "path", f.path)
                            }
                        }
                        true
                    }
                })
            }
            body.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    // ------------------------------------------------------------------ branches, stashes, tags, remotes, reflog

    private fun showBranches(mine: Int) {
        headerAction("New branch") { actions.newBranch() }
        headerAction("Fetch") { actions.network("Fetching", GitCommands.fetch()) }
        repo.status { st ->
            val title = (st as? GitResult.Ok)?.value?.title() ?: "HEAD"
            repo.branches { r ->
                load(mine, r) { list ->
                    val rows = ArrayList<Row>()
                    fun add(b: GitBranch) {
                        val sub = buildString {
                            if (b.ahead > 0) append("\u2191${b.ahead} ")
                            if (b.behind > 0) append("\u2193${b.behind} ")
                            if (b.gone) append("upstream gone  ")
                            else if (b.upstream != null && !b.remote) append("\u2192 ${b.upstream}  ")
                            append(b.subject)
                        }
                        rows.add(Row(b.name, sub, if (b.current) "\u2713" else "", GitUi.ADDED, GitUi.ago(b.time), { actions.branchMenu(b, title) }))
                    }
                    list.filter { !it.remote }.forEach(::add)
                    list.filter { it.remote }.forEach(::add)
                    if (rows.isEmpty()) message("No branches yet. Make the first commit.") else body.addView(rowsList(rows))
                }
            }
        }
    }

    private fun showStashes(mine: Int) {
        headerAction("Stash changes") {
            GitUi.ask(this, "Stash changes", listOf(Triple("Message (optional)", "", false)), "Stash") { v ->
                actions.run("Stash", GitCommands.stashPush(v[0].trim(), untracked = true))
            }
        }
        repo.stashes { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message("No stashes. A stash puts changes aside so you can switch branches.")
                body.addView(rowsList(list.map { s ->
                    Row(
                        s.message.ifBlank { "(no message)" }, "${s.ref}  \u00B7  on ${s.branch}  \u00B7  ${GitUi.ago(s.time)}",
                        tap = { GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.STASH, null, a = s.ref) },
                        long = { stashMenu(s) },
                    )
                }))
            }
        }
    }

    private fun stashMenu(s: GitStash) {
        GitUi.choose(this, s.ref, listOf("View changes", "Apply (keep the stash)", "Pop (apply and delete)", "New branch from it…", "Delete")) { i ->
            when (i) {
                0 -> GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.STASH, null, a = s.ref)
                1 -> actions.run("Apply", GitCommands.stashApply(s.ref), mayConflict = true)
                2 -> actions.run("Pop", GitCommands.stashPop(s.ref), mayConflict = true)
                3 -> GitUi.ask(this, "Branch from stash", listOf(Triple("Name", "", false)), "Create") { v ->
                    val n = v[0].trim()
                    if (GitCommands.validRefName(n)) actions.run("Branch", GitCommands.stashBranch(n, s.ref)) else GitUi.toast(this, "That is not a valid branch name")
                }
                else -> GitUi.confirm(this, "Delete ${s.ref}?", "The stashed changes are lost.", "Delete", danger = true) {
                    actions.run("Delete", GitCommands.stashDrop(s.ref))
                }
            }
        }
    }

    private fun showTags(mine: Int) {
        headerAction("New tag") {
            GitUi.ask(this, "New tag at HEAD", listOf(Triple("Name", "", false), Triple("Message (makes an annotated tag)", "", false)), "Tag") { v ->
                val n = v[0].trim()
                if (!GitCommands.validRefName(n)) GitUi.toast(this, "That is not a valid tag name")
                else actions.run("Tag", GitCommands.tag(n, null, v[1].trim().ifEmpty { null }))
            }
        }
        repo.tags { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message("No tags.")
                body.addView(rowsList(list.map { t ->
                    Row(t.name, t.subject, if (t.annotated) "\u2691" else "", GitUi.MODIFIED, GitUi.ago(t.time), { tagMenu(t) })
                }))
            }
        }
    }

    private fun tagMenu(t: GitTag) {
        val remotes = repo.remoteNames.toList()
        val extra = ArrayList<String>()
        val compare = ArrayList<() -> Unit>()
        actions.compareItems(t.name, t.name, extra, compare)
        val fixed = listOf("Check out (detached)", "Show its history", "Push to the remote", "Delete", "Delete on the remote", "Copy the name")
        GitUi.choose(this, t.name, fixed + extra) { i ->
            if (i >= fixed.size) {
                compare[i - fixed.size]()
                return@choose
            }
            when (i) {
                0 -> actions.run("Check out", GitCommands.detach(t.name))
                1 -> GitScreenActivity.open(this, repo.cwd, Tab.HISTORY, rev = t.name)
                2 -> GitCommands.pushTag(remotes.firstOrNull() ?: "origin", t.name).let { actions.network("Pushing", it) }
                3 -> GitUi.confirm(this, "Delete tag ${t.name}?", "Only here. A tag on the remote stays.", "Delete", danger = true) {
                    actions.run("Delete", GitCommands.deleteTag(t.name))
                }
                4 -> GitUi.confirm(this, "Delete ${t.name} on the remote?", "The tag is removed from the remote repository.", "Delete", danger = true) {
                    actions.network("Deleting", GitCommands.deleteRemoteTag(remotes.firstOrNull() ?: "origin", t.name))
                }
                else -> GitUi.copy(this, "tag", t.name)
            }
        }
    }

    private fun showRemotes(mine: Int) {
        headerAction("Add remote") {
            GitUi.ask(this, "Add a remote", listOf(Triple("Name", "origin", false), Triple("Address", "", false)), "Add") { v ->
                val name = v[0].trim()
                val url = v[1].trim()
                if (name.isEmpty() || url.isEmpty()) GitUi.toast(this, "Both are needed") else actions.run("Add remote", GitCommands.addRemote(name, url))
            }
        }
        repo.remotes { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message("No remotes. Add one to fetch, pull and push.")
                body.addView(rowsList(list.map { m ->
                    Row(m.name, if (m.pushUrl != m.fetchUrl) "${m.fetchUrl}\npush: ${m.pushUrl}" else m.fetchUrl, tap = { remoteMenu(m) })
                }))
            }
        }
    }

    private fun remoteMenu(m: GitRemote) {
        GitUi.choose(this, m.name, listOf("Fetch", "Test the connection", "Change the address…", "Rename…", "Remove", "Copy the address")) { i ->
            when (i) {
                0 -> actions.network("Fetching", GitCommands.fetch(m.name))
                1 -> actions.network("Checking ${m.name}", GitCommands.lsRemote(m.name)) { GitUi.toast(this, "The remote answered") }
                2 -> GitUi.ask(this, "Address of ${m.name}", listOf(Triple("Address", m.fetchUrl, false)), "Save") { v ->
                    val u = v[0].trim()
                    if (u.isNotEmpty()) actions.run("Change address", GitCommands.setRemoteUrl(m.name, u))
                }
                3 -> GitUi.ask(this, "Rename ${m.name}", listOf(Triple("New name", m.name, false)), "Rename") { v ->
                    val n = v[0].trim()
                    if (n.isNotEmpty()) actions.run("Rename", GitCommands.renameRemote(m.name, n))
                }
                4 -> GitUi.confirm(this, "Remove ${m.name}?", "Its branches in this repository are forgotten. Nothing changes on the server.", "Remove", danger = true) {
                    actions.run("Remove", GitCommands.removeRemote(m.name))
                }
                else -> GitUi.copy(this, "address", m.fetchUrl)
            }
        }
    }

    private fun showReflog(mine: Int) {
        repo.reflog(200, 0) { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message("The reflog is empty.")
                body.addView(rowsList(list.map { e ->
                    Row(e.message, "${e.short}  \u00B7  ${e.ref}", trail = GitUi.ago(e.time), tap = { reflogMenu(e) })
                }))
            }
        }
    }

    private fun reflogMenu(e: GitReflogEntry) {
        GitUi.choose(this, e.short + "  " + e.message.take(40), listOf("Show the commit", "Check out (detached)", "New branch here…", "Reset the branch to here (hard)…", "Copy the hash")) { i ->
            when (i) {
                0 -> {
                    tab = Tab.HISTORY
                    repo.show(e.hash) { r ->
                        if (r is GitResult.Ok) showCommit(r.value.commit) else GitUi.toast(this, "That commit is gone")
                    }
                }
                1 -> actions.run("Check out", GitCommands.detach(e.hash))
                2 -> actions.newBranch(e.hash)
                3 -> GitUi.confirm(this, "Hard reset to ${e.short}?", "Changes that are not committed are lost.", "Reset", danger = true) {
                    actions.run("Reset", GitCommands.reset("hard", e.hash))
                }
                else -> GitUi.copy(this, "hash", e.hash)
            }
        }
    }

    // ------------------------------------------------------------------ settings

    private fun showSettings(mine: Int) {
        val keys = listOf(
            Triple("user.name", "Name on commits", "global"),
            Triple("user.email", "E-mail on commits", "global"),
            Triple("init.defaultBranch", "Branch name for new repositories", "global"),
            Triple("pull.rebase", "Pull rebases (true or false)", "global"),
            Triple("core.autocrlf", "Line endings (input, true or false)", "global"),
            Triple("credential.helper", "Remember logins (store keeps them in a file)", "global"),
        )
        // A setting of the app, not of git.
        val bars = GitEditorMarks.enabled(this)
        headerAction(if (bars) "Editor change bars: on" else "Editor change bars: off") {
            GitEditorMarks.setEnabled(this, !bars)
            show()
        }
        val values = arrayOfNulls<String>(keys.size)
        var pending = keys.size
        fun draw() {
            if (mine != generation || !alive()) return
            body.removeAllViews()
            val rows = ArrayList<Row>()
            for ((i, k) in keys.withIndex()) {
                rows.add(Row(k.second, (values[i] ?: "").ifEmpty { "not set" } + "\n" + k.first, tap = {
                    GitUi.ask(this, k.second, listOf(Triple(k.first, values[i].orEmpty(), false)), "Save", message = "Saved in git's global settings in Termux. Leave it empty to remove it.") { v ->
                        val t = v[0].trim()
                        val args = if (t.isEmpty()) GitCommands.unsetConfig(k.first) else GitCommands.setConfig(k.first, t)
                        repo.exec(args) { r ->
                            // Removing a setting that was never there ends with 5, which is fine.
                            val code = (r as? GitResult.Ok)?.value?.exit
                            if (r is GitResult.Failed || (code != 0 && !(t.isEmpty() && code == 5))) {
                                GitUi.showMessage(this, "Could not save", (r as? GitResult.Ok)?.value?.message() ?: (r as GitResult.Failed).failure.words())
                            } else show()
                        }
                    }
                }))
            }
            rows.add(Row("Git version", "Looking…"))
            val list = rowsList(rows)
            body.addView(list)
            GitHub.probe(repo.cwd) { p ->
                if (mine != generation || !alive()) return@probe
                val text = (p as? GitResult.Ok)?.value?.version?.ifBlank { "installed" } ?: "unknown"
                rows[rows.size - 1] = Row("Git version", text)
                (list.adapter as? BaseAdapter)?.notifyDataSetChanged()
            }
        }
        for ((i, k) in keys.withIndex()) {
            repo.exec(GitCommands.getConfig(k.first)) { r ->
                values[i] = (r as? GitResult.Ok)?.value?.takeIf { it.ok }?.out?.trim()
                if (--pending == 0) draw()
            }
        }
    }

    // ------------------------------------------------------------------ blame

    private fun showBlame(mine: Int) {
        val file = path ?: return message("No file.")
        message("Working out who wrote each line…")
        repo.blame(file, rev) { r ->
            load(mine, r) { lines ->
                if (lines.isEmpty()) return@load message("Nothing to show.")
                body.removeAllViews()
                val list = ListView(this).apply {
                    divider = null
                    setBackgroundColor(palette.editor)
                }
                val shades = intArrayOf(palette.editor, palette.rail)
                var shade = 0
                val bands = IntArray(lines.size)
                for (i in lines.indices) {
                    if (i > 0 && lines[i].sha != lines[i - 1].sha) shade = 1 - shade
                    bands[i] = shade
                }
                list.adapter = object : BaseAdapter() {
                    override fun getCount() = lines.size
                    override fun getItem(position: Int): Any = lines[position]
                    override fun getItemId(position: Int) = position.toLong()
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val l = lines[position]
                        val first = position == 0 || lines[position - 1].sha != l.sha
                        val row = LinearLayout(this@GitScreenActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setBackgroundColor(shades[bands[position]])
                        }
                        row.addView(
                            TextView(this@GitScreenActivity).apply {
                                text = if (!first) "" else if (l.uncommitted) "not committed" else "${l.short} ${l.author.take(12)}\n${GitUi.ago(l.time)}"
                                setTextColor(if (l.uncommitted) GitUi.MODIFIED else palette.muted)
                                textSize = 9.5f
                                typeface = Typeface.MONOSPACE
                                setPadding(dp(6), dp(2), dp(4), dp(2))
                            },
                            LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT),
                        )
                        row.addView(
                            TextView(this@GitScreenActivity).apply {
                                text = "${l.line}"
                                setTextColor(palette.muted)
                                textSize = 10f
                                typeface = Typeface.MONOSPACE
                                gravity = Gravity.END
                                setPadding(0, dp(2), dp(6), dp(2))
                            },
                            LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT),
                        )
                        row.addView(
                            TextView(this@GitScreenActivity).apply {
                                text = l.text
                                setTextColor(palette.code)
                                textSize = 11.5f
                                typeface = Typeface.MONOSPACE
                                setPadding(0, dp(2), dp(6), dp(2))
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        return row
                    }
                }
                list.setOnItemClickListener { _, _, i, _ ->
                    val l = lines[i]
                    if (!l.uncommitted) {
                        repo.show(l.sha) { res -> if (res is GitResult.Ok) {
                            tab = Tab.HISTORY
                            showCommit(res.value.commit)
                        } }
                    }
                }
                body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
    }

    companion object {
        private const val EXTRA_CWD = "cwd"
        private const val EXTRA_TAB = "tab"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_REV = "rev"

        /** The most lanes the graph draws; more are squeezed into the last one. */
        private const val MAX_LANES = 10

        /** Opens a git screen. [path] is a file (for its history or blame) and [rev] a branch, tag or commit to start from. */
        fun open(context: Context, cwd: String, tab: Tab, path: String? = null, rev: String? = null) {
            context.startActivity(
                Intent(context, GitScreenActivity::class.java)
                    .putExtra(EXTRA_CWD, cwd)
                    .putExtra(EXTRA_TAB, tab.name)
                    .putExtra(EXTRA_PATH, path)
                    .putExtra(EXTRA_REV, rev),
            )
        }
    }
}

// The Plugins pages' logic, with no React and no imports so that the build (scripts/social.mjs), the smoke test and
// the page all use the same code. The snapshot it reads is written by scripts/fetch-plugins.mjs.

const MIN_WORD = 2
const MAX_WORD = 30
const MAX_QUERY_WORDS = 5

/** Lower case runs of letters and digits, at least two long: the way the app's own search splits words. */
export function tokenize(text) {
  return String(text ?? '')
    .toLowerCase()
    .split(/[^\p{L}\p{N}]+/u)
    .map((w) => [...w].slice(0, MAX_WORD).join(''))
    .filter((w) => [...w].length >= MIN_WORD)
}

// ---------- what a plugin asks for ----------

/** The sentence for `total` permissions, `strong` of them with a strong warning; the app's review says it the same way. */
export function summaryOf(total, strong) {
  if (total === 0) return 'It asks for no permissions.'
  const asks = total === 1 ? 'It asks for 1 permission' : `It asks for ${total} permissions`
  if (strong === 0) return `${asks}, none with a strong warning.`
  return strong === 1 ? `${asks}, 1 with a strong warning.` : `${asks}, ${strong} with a strong warning.`
}

// A plugin that is built on the device runs commands, whether it declares the permission or not.
const addsBuild = (entry) => entry.builds && !entry.permissions.some((p) => p.name === 'terminal.run')

export function entrySummary(entry) {
  const extra = addsBuild(entry) ? 1 : 0
  return summaryOf(entry.permissions.length + extra, entry.permissions.filter((p) => p.strong).length + extra)
}

/** What it asks for in words, the strong ones first: [{ text, strong }]. `titles` are the registry's names for permissions. */
export function permissionLines(entry, titles = {}) {
  const lines = entry.permissions.map((p) => {
    const title = titles[p.name] || p.name
    return { text: p.scope.length ? `${title}: ${p.scope.join(', ')}` : title, strong: p.strong, optional: p.optional }
  })
  if (addsBuild(entry)) lines.push({ text: `${titles['terminal.run'] || 'Run commands'}: to build it from its source`, strong: true, optional: false })
  return [...lines.filter((l) => l.strong), ...lines.filter((l) => !l.strong)]
}

// ---------- addresses ----------

/** The link that opens the app on the review of a plugin's newest version; the app reads only this exact shape. */
export const installLink = (repo) => `whatcode://plugin/install?repo=${encodeURIComponent(repo)}`
export const repoUrl = (repo) => `https://github.com/${repo}`
/** The address of a plugin's page inside the site, without the site's base. */
export const pluginPath = (id) => `/plugins/${encodeURIComponent(id)}`

/** An id the way a plugin's manifest writes it; the pages are named after it, so nothing else is taken. */
export const validPluginId = (id) => typeof id === 'string' && id.length <= 80 && /^[a-z][a-z0-9]*(\.[a-z0-9][a-z0-9-]*)+$/.test(id)

// ---------- the snapshot ----------

/**
 * Makes the snapshot ready to use: { plugins, byId, titles, generatedAt }.
 * Throws when it is not a snapshot this site understands.
 */
export function indexPlugins(data) {
  if (!data || data.version !== 1 || !Array.isArray(data.plugins)) throw new Error('format')
  const plugins = data.plugins.filter((p) => p && typeof p.id === 'string' && typeof p.name === 'string' && typeof p.repo === 'string')
  return {
    plugins,
    byId: new Map(plugins.map((p) => [p.id, p])),
    titles: data.permissions && typeof data.permissions === 'object' ? data.permissions : {},
    generatedAt: data.generatedAt ?? null,
  }
}

// ---------- searching ----------

const wordsOf = new WeakMap()
function wordsFor(entry) {
  let words = wordsOf.get(entry)
  if (!words) {
    words = {
      name: tokenize(entry.name),
      tags: entry.tags.flatMap(tokenize),
      all: new Set([entry.id, entry.name, entry.description, entry.author, entry.repo, ...entry.tags].flatMap(tokenize)),
    }
    wordsOf.set(entry, words)
  }
  return words
}

/** The words of a search box, for matching and for marking. */
export const queryWords = (query) => [...new Set(tokenize(query))].slice(0, MAX_QUERY_WORDS)

/**
 * The plugins that have every word of `query` at the start of one of their words (id, name, description, author, tags,
 * repository), best first: a word counts most in the name, then in the tags, then anywhere else. No words: all of them,
 * in the order of their names.
 */
export function searchPlugins(plugins, query) {
  const words = queryWords(query)
  if (!words.length) return plugins
  const starts = (list, w) => list.some((t) => t.startsWith(w))
  return plugins
    .map((entry) => {
      const have = wordsFor(entry)
      if (!words.every((w) => starts([...have.all], w))) return null
      return { entry, score: words.reduce((sum, w) => sum + (starts(have.name, w) ? 3 : starts(have.tags, w) ? 2 : 1), 0) }
    })
    .filter(Boolean)
    .sort((a, b) => b.score - a.score || a.entry.name.toLowerCase().localeCompare(b.entry.name.toLowerCase(), 'en') || (a.entry.id < b.entry.id ? -1 : 1))
    .map((r) => r.entry)
}

/** The words after a version's tag in a list: whether it is the newest, a pre-release or a tag without a release, and its date. */
export const versionMarks = (version, newestTag) =>
  [version.tag === newestTag && 'newest', version.prerelease && 'pre-release', !version.release && 'tag', version.date].filter(Boolean)

/** The `count` most used tags of the plugins, most used first, as [{ tag, count }]; tags with the same count by name. */
export function topTags(plugins, count = 8) {
  const counts = new Map()
  for (const p of plugins) {
    for (const t of new Set(p.tags.map((x) => x.toLowerCase()))) counts.set(t, (counts.get(t) ?? 0) + 1)
  }
  return [...counts]
    .map(([tag, n]) => ({ tag, count: n }))
    .sort((a, b) => b.count - a.count || (a.tag < b.tag ? -1 : 1))
    .slice(0, count)
}

/** A number from 0 to 359 for a plugin's icon color, the same every time for the same id. */
export function hueOf(id) {
  let h = 0
  for (const c of String(id)) h = (h * 31 + c.codePointAt(0)) % 360
  return h
}

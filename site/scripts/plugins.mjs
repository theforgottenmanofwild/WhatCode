// Reads the public plugin registry (the data/ folder of the plugin registry repository) and turns it into the snapshot
// the Plugins pages show.
//
//   public/plugin-data/index.json          { version, available, generatedAt, permissions, plugins: [...] }
//   public/plugin-data/versions/<id>.json  { versions: [...] }, one plugin's releases and tags, read when its page opens
//   public/plugin-data/details/<id>.json   { readme, changelog, contributors, ... }, copied from the plugin's repository
//
// Everything read here comes from outside, so it is checked the way the app checks it (RegistryFiles.kt): files are
// capped, a format number higher than this reader knows is an error, a plugin that does not fit is left out, text is
// cleaned and every list is capped. No Vite and no network of its own (`fetch` is given), so the smoke test can run it.

/** Where the registry is, as GitHub serves its raw files. The same address as the app's (RegistryAddress.kt). */
export const DEFAULT_REGISTRY = 'https://raw.githubusercontent.com/theforgottenmanofwild/whatcode-plugins/main/data/'

export const FORMAT = 1
export const SNAPSHOT_VERSION = 1
const MAX_FILE_BYTES = 512 * 1024
const MAX_ENTRY_FILES = 200
const MAX_PLUGINS = 5000
const MAX_VERSIONS = 300
const MAX_PERMISSIONS = 40
const MAX_TAGS = 10
const MAX_SCOPE = 20
const PARALLEL = 8

const ID = /^[a-z][a-z0-9]*(\.[a-z0-9][a-z0-9-]*)+$/
const SLUG = /^[A-Za-z0-9][A-Za-z0-9-]{0,38}\/[A-Za-z0-9._-]{1,100}$/
const FILE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,80}\.json$/
const DATE = /^\d{4}-\d{2}-\d{2}$/

export const validId = (id) => typeof id === 'string' && id.length <= 80 && ID.test(id)

/** Text from outside made safe to show: control characters and the ones that turn text around become spaces. */
export function clean(text, max) {
  if (typeof text !== 'string') return ''
  const one = text.replace(/[\u0000-\u001f\u007f\u200e\u200f\u202a-\u202e\u2066-\u2069]/g, ' ').replace(/ {2,}/g, ' ').trim()
  return [...one].slice(0, max).join('')
}

const goodTag = (t) =>
  typeof t === 'string' && t.length > 0 && t.length <= 100 && !/[\u0000-\u0020\u007f]/.test(t) && t.split('/').every((s) => s && s !== '.' && s !== '..')

export class RegistryError extends Error {}

async function fetchJson(fetch, base, path) {
  if (!(path === 'index.json' || /^[a-z]{1,20}\/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\.json$/.test(path)) || path.includes('..')) {
    throw new RegistryError(`the registry named a file it should not (${clean(String(path), 60)})`)
  }
  // No credentials of any kind go to the registry, which is public.
  const res = await fetch(base + path, { headers: { 'User-Agent': 'whatcode-site' }, signal: AbortSignal.timeout(30_000) })
  if (!res.ok) throw new RegistryError(`${path}: answered ${res.status}`)
  const length = Number(res.headers?.get?.('content-length'))
  if (Number.isFinite(length) && length > MAX_FILE_BYTES) throw new RegistryError(`${path}: larger than ${MAX_FILE_BYTES} bytes`)
  const bytes = new Uint8Array(await res.arrayBuffer())
  if (bytes.length > MAX_FILE_BYTES) throw new RegistryError(`${path}: larger than ${MAX_FILE_BYTES} bytes`)
  let data
  try {
    data = JSON.parse(new TextDecoder().decode(bytes).replace(/^\uFEFF/, ''))
  } catch {
    throw new RegistryError(`${path}: not valid JSON`)
  }
  if (!data || typeof data !== 'object' || Array.isArray(data)) throw new RegistryError(`${path}: not a plugin list file`)
  if (data.format !== FORMAT) {
    throw new RegistryError(`${path}: format ${String(data.format)}, and this site reads format ${FORMAT}`)
  }
  return data
}

const list = (v) => (Array.isArray(v) ? v : [])

/** One plugin as the site keeps it, or null when it does not fit. */
export function cleanEntry(m) {
  if (!m || typeof m !== 'object') return null
  if (!validId(m.id) || typeof m.repo !== 'string' || !SLUG.test(m.repo) || m.repo.split('/')[1].toLowerCase().endsWith('.git')) return null
  const name = clean(m.name, 60)
  if (!name) return null
  const permissions = list(m.permissions)
    .slice(0, MAX_PERMISSIONS)
    .filter((p) => p && typeof p.name === 'string' && p.name.length <= 40)
    .map((p) => ({
      name: p.name,
      scope: list(p.scope).slice(0, MAX_SCOPE).map((s) => clean(s, 80)).filter(Boolean),
      strong: p.strong === true,
      optional: p.mode === 'slack',
    }))
  return {
    id: m.id,
    repo: m.repo,
    name,
    description: clean(m.description, 500),
    author: clean(m.author, 80),
    tags: list(m.tags).slice(0, MAX_TAGS).map((t) => clean(t, 40)).filter(Boolean),
    version: clean(m.version, 40),
    tag: goodTag(m.tag) ? m.tag : null,
    permissions,
    builds: m.build === true,
    stale: m.stale === true,
  }
}

/** One plugin's versions, newest first as the registry wrote them. */
export function cleanVersions(file, id) {
  if (file.id !== id) throw new RegistryError(`versions/${id}.json is for another plugin`)
  return list(file.versions)
    .slice(0, MAX_VERSIONS)
    .filter((v) => v && goodTag(v.tag))
    .map((v) => ({
      tag: v.tag,
      release: v.release === true,
      prerelease: v.prerelease === true,
      date: typeof v.date === 'string' && DATE.test(v.date) ? v.date : null,
    }))
}

const RAW = 'https://raw.githubusercontent.com'
const API = 'https://api.github.com'
const MAX_ABOUT_BYTES = 100 * 1024
const MAX_ABOUT_DOWNLOAD = 2_000_000
const MAX_CONTRIBUTORS = 100
const MAX_RELEASES = 30
const LOGIN = /^[A-Za-z0-9][A-Za-z0-9-]{0,38}$/

const refPath = (ref) => ref.split('/').map(encodeURIComponent).join('/')

/** A fetch for GitHub: the token, when there is one, goes to the API and nowhere else. */
export function githubFetch(token = '', fetch = globalThis.fetch) {
  return (url, init = {}) => {
    const headers = { 'User-Agent': 'whatcode-site', ...init.headers }
    if (token && url.startsWith(`${API}/`)) headers.Authorization = `Bearer ${token}`
    return fetch(url, { ...init, headers, signal: AbortSignal.timeout(30_000) })
  }
}

/** Text from a repository made safe to keep: no control characters, one kind of line end. Null when nothing is left. */
function tidyText(text) {
  const one = text
    .replace(/^\uFEFF/, '')
    .replace(/\r\n?/g, '\n')
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f\u200e\u200f\u202a-\u202e\u2066-\u2069]/g, '')
    .trim()
  return one || null
}

/** At most `max` bytes of a text, cut at the end of a line. */
function capText(text, max) {
  const bytes = new TextEncoder().encode(text)
  if (bytes.length <= max) return { text, truncated: false }
  let cut = new TextDecoder().decode(bytes.slice(0, max)).replace(/\uFFFD+$/, '')
  const line = cut.lastIndexOf('\n')
  if (line > cut.length / 2) cut = cut.slice(0, line)
  return { text: cut.trimEnd(), truncated: true }
}

/** A text file of a repository: null when it is not there, an error when GitHub could not be read. */
async function readText(fetch, url) {
  const res = await fetch(url)
  if (res.status === 404) return null
  if (!res.ok) throw new RegistryError(`${res.status}`)
  const length = Number(res.headers?.get?.('content-length'))
  if (Number.isFinite(length) && length > MAX_ABOUT_DOWNLOAD) return null
  const bytes = new Uint8Array(await res.arrayBuffer())
  if (bytes.length > MAX_ABOUT_DOWNLOAD) return null
  const text = tidyText(new TextDecoder().decode(bytes))
  return text ? capText(text, MAX_ABOUT_BYTES) : null
}

async function readList(fetch, url) {
  const res = await fetch(url, { headers: { Accept: 'application/vnd.github+json' } })
  if (!res.ok) throw new RegistryError(`${res.status}`)
  const bytes = new Uint8Array(await res.arrayBuffer())
  if (bytes.length > MAX_ABOUT_DOWNLOAD) throw new RegistryError('too large')
  const data = JSON.parse(new TextDecoder().decode(bytes))
  if (!Array.isArray(data)) throw new RegistryError('not a list')
  return data
}

/** The release notes of a repository as one Markdown text, newest first. */
export function releasesMarkdown(releases) {
  return list(releases)
    .filter((r) => r && r.draft !== true && goodTag(r.tag_name) && typeof r.body === 'string' && tidyText(r.body))
    .slice(0, MAX_RELEASES)
    .map((r) => {
      const day = typeof r.published_at === 'string' ? r.published_at.slice(0, 10) : ''
      return `## ${clean(r.tag_name, 100)}${DATE.test(day) ? ` (${day})` : ''}\n\n${tidyText(r.body)}`
    })
    .join('\n\n')
}

/** The people who committed, most commits first; bots and names that are not GitHub names are left out. */
export function cleanContributors(people) {
  return list(people)
    .filter((m) => m && typeof m.login === 'string' && LOGIN.test(m.login) && m.type !== 'Bot')
    .slice(0, MAX_CONTRIBUTORS)
    .map((m) => ({ login: m.login, commits: Number.isInteger(m.contributions) && m.contributions >= 0 ? m.contributions : 0 }))
}

/**
 * What a plugin's page shows besides the registry's entry: its readme, its changelog (or, without one, its release
 * notes) and its contributors, read the way the app reads them (PluginAbout.kt): at the newest version's tag, and on
 * the default branch when there is no such tag. Each part is read on its own, so one that fails leaves the others.
 * Returns null when GitHub could not be reached for any of them.
 */
export async function readDetails(fetch, plugin) {
  const refs = plugin.tag ? [`refs/tags/${refPath(plugin.tag)}`, 'HEAD'] : ['HEAD']
  let reached = 0
  const attempt = async (work) => {
    try {
      const result = await work()
      reached++
      return result
    } catch {
      return null
    }
  }
  const file = (names) => async () => {
    for (const ref of refs) {
      for (const name of names) {
        const got = await readText(fetch, `${RAW}/${plugin.repo}/${ref}/${name}`)
        if (got) return got
      }
    }
    return null
  }
  const readme = await attempt(file(['README.md', 'readme.md']))
  let changelog = await attempt(file(['CHANGELOG.md', 'changelog.md']))
  let changelogFrom = changelog ? 'file' : null
  if (!changelog) {
    const notes = await attempt(async () => {
      const text = releasesMarkdown(await readList(fetch, `${API}/repos/${plugin.repo}/releases?per_page=${MAX_RELEASES}`))
      return text ? capText(text, MAX_ABOUT_BYTES) : null
    })
    if (notes) {
      changelog = notes
      changelogFrom = 'releases'
    }
  }
  const people = await attempt(async () => cleanContributors(await readList(fetch, `${API}/repos/${plugin.repo}/contributors?per_page=100`)))
  if (reached === 0) return null
  return {
    version: 1,
    ref: plugin.tag,
    readme: readme?.text ?? null,
    readmeTruncated: readme?.truncated === true,
    changelog: changelog?.text ?? null,
    changelogFrom,
    changelogTruncated: changelog?.truncated === true,
    contributors: people ?? [],
  }
}

async function inParallel(items, work) {
  let next = 0
  await Promise.all(
    Array.from({ length: Math.min(PARALLEL, items.length) }, async () => {
      while (next < items.length) await work(items[next++])
    }),
  )
}

/**
 * Reads the whole registry. Returns a Map of path (inside the snapshot's folder) to text. Throws RegistryError when the
 * registry cannot be used at all (unreachable, not a registry, a newer format); one plugin whose versions cannot be
 * read just has no versions file.
 */
export async function buildSnapshot({ base = DEFAULT_REGISTRY, fetch = globalThis.fetch, repoFetch = null, now = () => new Date() } = {}) {
  if (!base.startsWith('https://') || !base.endsWith('/')) throw new RegistryError('the registry address must be an https folder')
  let index
  try {
    index = await fetchJson(fetch, base, 'index.json')
  } catch (e) {
    if (e instanceof RegistryError) throw e
    throw new RegistryError(`the registry could not be reached (${e.message})`)
  }
  const files = list(index.entries).slice(0, MAX_ENTRY_FILES + 1)
  if (files.length > MAX_ENTRY_FILES) throw new RegistryError('the registry is larger than this site reads')

  const plugins = []
  const seen = new Set()
  for (const f of files) {
    const path = typeof f?.file === 'string' && f.file.startsWith('entries/') && FILE.test(f.file.slice(8)) ? f.file : null
    if (!path) throw new RegistryError('the registry named a file it should not')
    for (const raw of list((await fetchJson(fetch, base, path)).plugins)) {
      const entry = cleanEntry(raw)
      if (!entry || seen.has(entry.id)) continue
      seen.add(entry.id)
      plugins.push(entry)
      if (plugins.length > MAX_PLUGINS) throw new RegistryError('the registry is larger than this site reads')
    }
  }
  plugins.sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase(), 'en') || (a.id < b.id ? -1 : 1))

  const titles = {}
  for (const [key, value] of Object.entries(index.permissions && typeof index.permissions === 'object' ? index.permissions : {}).slice(0, MAX_PERMISSIONS * 2)) {
    if (key.length <= 40) titles[key] = clean(value, 60)
  }

  const folder = typeof index.versions === 'string' && /^[a-z]{1,20}\/$/.test(index.versions) ? index.versions : 'versions/'
  const out = new Map()
  await inParallel(plugins, async (p) => {
    try {
      const versions = cleanVersions(await fetchJson(fetch, base, `${folder}${p.id}.json`), p.id)
      out.set(`versions/${p.id}.json`, JSON.stringify({ versions }))
    } catch {
      // A plugin without a versions file shows no versions; the rest of the registry is still shown.
    }
  })
  // Readmes, changelogs and contributors come from each plugin's own repository, only when a `repoFetch` is given.
  if (repoFetch) {
    await inParallel(plugins, async (p) => {
      try {
        const details = await readDetails(repoFetch, p)
        if (details) out.set(`details/${p.id}.json`, JSON.stringify(details))
      } catch {
        // A plugin without a details file shows no readme; the rest of the registry is still shown.
      }
    })
  }
  out.set('index.json', JSON.stringify({ version: SNAPSHOT_VERSION, available: true, generatedAt: now().toISOString(), permissions: titles, plugins }))
  return out
}

/** The snapshot of a build that could not read the registry: the Plugins pages say so and the plugin pages are left out. */
export const unavailable = (reason, now = () => new Date()) =>
  JSON.stringify({ version: SNAPSHOT_VERSION, available: false, reason, generatedAt: now().toISOString() })

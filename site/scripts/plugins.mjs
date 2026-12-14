// Reads the public plugin registry (the data/ folder of the plugin registry repository) and turns it into the snapshot
// the Plugins pages show.
//
//   public/plugin-data/index.json          { version, available, generatedAt, permissions, plugins: [...] }
//   public/plugin-data/versions/<id>.json  { versions: [...] }, one plugin's releases and tags, read when its page opens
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
export async function buildSnapshot({ base = DEFAULT_REGISTRY, fetch = globalThis.fetch, now = () => new Date() } = {}) {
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
  out.set('index.json', JSON.stringify({ version: SNAPSHOT_VERSION, available: true, generatedAt: now().toISOString(), permissions: titles, plugins }))
  return out
}

/** The snapshot of a build that could not read the registry: the Plugins pages say so and the plugin pages are left out. */
export const unavailable = (reason, now = () => new Date()) =>
  JSON.stringify({ version: SNAPSHOT_VERSION, available: false, reason, generatedAt: now().toISOString() })

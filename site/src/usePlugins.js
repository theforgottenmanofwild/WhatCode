import { useCallback, useEffect, useState } from 'react'
import { indexPlugins } from './plugins.js'
import { useLazy } from './useSource.js'

// The snapshot is a folder next to the page, written at build time (scripts/fetch-plugins.mjs).
const FOLDER = `${import.meta.env.BASE_URL}plugin-data/`

async function getJson(name, signal) {
  const res = await fetch(`${FOLDER}${name}`, { signal, cache: 'no-cache' })
  if (res.status === 404) throw new Error('missing')
  if (!res.ok) throw new Error(`http-${res.status}`)
  try {
    return await res.json()
  } catch {
    // a dev server answers an unknown file with the home page
    throw new Error('missing')
  }
}

/**
 * Loads and indexes the snapshot.
 *   { status: 'ready', registry }                   the plugins, indexed (see plugins.js)
 *   { status: 'unavailable', reason, generatedAt }  the build could not read the plugin list
 * Throws when the file is missing or is not a snapshot this site understands.
 */
export async function loadPlugins(signal) {
  const data = await getJson('index.json', signal)
  if (data?.version !== 1) throw new Error('format')
  if (!data.available) return { status: 'unavailable', reason: data.reason ?? 'unknown', generatedAt: data.generatedAt ?? null }
  return { status: 'ready', registry: indexPlugins(data) }
}

// Moving between plugin pages must not fetch again, so a loaded snapshot is kept for the life of the page.
let loaded = null

/** status: loading | ready | unavailable | error */
export function usePlugins() {
  const [state, setState] = useState(() => loaded ?? { status: 'loading' })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    if (loaded && attempt === 0) return
    const controller = new AbortController()
    setState({ status: 'loading' })
    loadPlugins(controller.signal)
      .then((result) => {
        loaded = result
        setState(result)
      })
      .catch((err) => {
        if (err.name !== 'AbortError') setState({ status: 'error', reason: err.message })
      })
    return () => controller.abort()
  }, [attempt])

  const retry = useCallback(() => setAttempt((n) => n + 1), [])
  return { ...state, retry }
}

const versionFiles = new Map()

/** The versions of one plugin: [{ tag, release, prerelease, date }], newest first. Read once and kept. */
function loadVersions(id) {
  if (!versionFiles.has(id)) {
    versionFiles.set(
      id,
      getJson(`versions/${encodeURIComponent(id)}.json`).then((data) => {
        if (!Array.isArray(data?.versions)) throw new Error('format')
        return data.versions.filter((v) => v && typeof v.tag === 'string')
      }),
    )
    versionFiles.get(id).catch(() => versionFiles.delete(id))
  }
  return versionFiles.get(id)
}

/** { status: 'loading' | 'ready' | 'error', data } for the versions of the plugin `id`. */
export const useVersions = (id) => useLazy(`versions:${id}`, () => loadVersions(id), Boolean(id))

const detailFiles = new Map()

const text = (v) => (typeof v === 'string' && v.length > 0 ? v : null)

/**
 * What a plugin's page shows besides its entry: { ref, readme, readmeTruncated, changelog, changelogFrom,
 * changelogTruncated, contributors: [{ login, commits }] }. Read once and kept. Rejects when the build could not read
 * the plugin's repository, so the page says so and the rest of it still works.
 */
function loadDetails(id) {
  if (!detailFiles.has(id)) {
    detailFiles.set(
      id,
      getJson(`details/${encodeURIComponent(id)}.json`).then((data) => {
        if (data?.version !== 1) throw new Error('format')
        return {
          ref: text(data.ref),
          readme: text(data.readme),
          readmeTruncated: data.readmeTruncated === true,
          changelog: text(data.changelog),
          changelogFrom: data.changelogFrom === 'releases' ? 'releases' : data.changelog ? 'file' : null,
          changelogTruncated: data.changelogTruncated === true,
          contributors: (Array.isArray(data.contributors) ? data.contributors : [])
            .filter((c) => c && typeof c.login === 'string' && /^[A-Za-z0-9][A-Za-z0-9-]{0,38}$/.test(c.login))
            .map((c) => ({ login: c.login, commits: Number.isInteger(c.commits) && c.commits >= 0 ? c.commits : 0 })),
        }
      }),
    )
    detailFiles.get(id).catch(() => detailFiles.delete(id))
  }
  return detailFiles.get(id)
}

/** { status: 'loading' | 'ready' | 'error', data } for the readme, changelog and contributors of the plugin `id`. */
export const useDetails = (id) => useLazy(`details:${id}`, () => loadDetails(id), Boolean(id))

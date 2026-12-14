// The site has real addresses, so a page can be linked, bookmarked and reloaded: /docs/key-rows, not /#/docs/key-rows.
//   /                         home (also /download)
//   /docs                     documentation index
//   /docs/key-rows            one page
//   /docs/key-rows#changing-the-keys   a heading inside a page
//   /changelog                the notes of every stable release
//   /sitemap                  every page of the site, listed when the page is opened
//   /forums                   the forums: every category and discussion
//   /forums/c/q-a             one category
//   /forums/12                one discussion
//   /forums/12#comment-ID     a comment inside it
//   /plugins                  the public list of plugins, searched in the page
//   /plugins/com.a.todo-lens  one plugin: what it asks for, its versions and the button that opens it in the app
//   /source                   the code: the files at the top, the README, the languages, tags and people
//   /source/tree/app/src      one folder
//   /source/blob/README.md    one file (#L10 or #L10-L20 marks lines)
//   /source/commits           every commit; /source/history/PATH the commits that touched a file or folder
//   /source/commit/SHA        one commit with its diff
//   /source/tags              the tags
//   /source/search/code/foo   find files (files) or text in the code (code)
// On a GitHub Pages project site all of these come after /name (see base.js). parseRoute takes what comes after that.
import { BASE } from './base.js'

const safe = (s) => {
  try {
    return decodeURIComponent(s)
  } catch {
    return s
  }
}

/** The route for an address inside the site, with its #anchor: parseRoute('/docs/key-rows#changing-the-keys'). */
export function parseRoute(address = '') {
  const [path = '', anchor = ''] = address.split('#')
  const parts = path.split('/').filter(Boolean)
  if (parts.length === 0 || parts[0] === 'download') return { page: 'home', slug: null, anchor: safe(anchor) }
  if (parts[0] === 'docs') return { page: 'docs', slug: parts[1] ? safe(parts[1]) : null, anchor: safe(anchor) }
  if (parts[0] === 'changelog') return { page: 'changelog', slug: null, anchor: safe(anchor) }
  if (parts[0] === 'sitemap' && parts.length === 1) return { page: 'sitemap', slug: null, anchor: safe(anchor) }
  if (parts[0] === 'forums') {
    const rest = parts.slice(1)
    const forums = { page: 'forums', slug: null, category: null, thread: null, anchor: safe(anchor) }
    if (rest.length === 0 || (rest.length === 1 && rest[0] === 'c')) return forums
    if (rest.length === 2 && rest[0] === 'c') return { ...forums, category: safe(rest[1]) }
    if (rest.length === 1 && /^[1-9]\d{0,8}$/.test(rest[0])) return { ...forums, thread: Number(rest[0]) }
  }
  if (parts[0] === 'plugins' && parts.length <= 2) return { page: 'plugins', slug: parts[1] ? safe(parts[1]) : null, anchor: safe(anchor) }
  if (parts[0] === 'source') {
    const base = {
      page: 'source',
      slug: null,
      category: null,
      thread: null,
      view: 'home',
      path: '',
      sha: null,
      mode: null,
      query: '',
      anchor: safe(anchor),
    }
    const [view, ...more] = parts.slice(1)
    const path = more.map(safe).join('/')
    if (!view) return base
    if (view === 'tree') return { ...base, view: path ? 'tree' : 'home', path }
    if (view === 'blob' && path) return { ...base, view: 'blob', path }
    if (view === 'history') return { ...base, view: path ? 'history' : 'commits', path }
    if (view === 'commits' && !more.length) return { ...base, view: 'commits' }
    if (view === 'commit' && more.length === 1 && /^[0-9a-f]{4,40}$/i.test(more[0])) {
      return { ...base, view: 'commit', sha: more[0].toLowerCase() }
    }
    if (view === 'tags' && !more.length) return { ...base, view: 'tags' }
    if (view === 'search' && more.length <= 2 && (!more[0] || more[0] === 'files' || more[0] === 'code')) {
      return { ...base, view: 'search', mode: more[0] ?? 'files', query: more[1] ? safe(more[1]) : '' }
    }
  }
  return { page: 'missing', slug: null, anchor: '' }
}

// ---------- moving around without reloading ----------

/** The part of a path that comes after the site's base, or null when the path is not part of this site. */
export function stripBase(pathname) {
  if (!BASE) return pathname || '/'
  if (pathname === BASE) return '/'
  return pathname.startsWith(`${BASE}/`) ? pathname.slice(BASE.length) : null
}

/** Whether the user prefers reduced motion. Safe during SSR. */
export function prefersReducedMotion() {
  return typeof window !== 'undefined' && Boolean(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)
}

/** Scroll an element into view while respecting prefers-reduced-motion. */
export function scrollIntoViewCalm(el, { block = 'start', smooth = true } = {}) {
  if (!el || typeof el.scrollIntoView !== 'function') return
  el.scrollIntoView({
    behavior: smooth && !prefersReducedMotion() ? 'smooth' : 'auto',
    block,
  })
}

let activeTransition = null

/** Run a DOM update inside a view transition when supported and motion is allowed. */
export function runViewTransition(update) {
  if (
    typeof document === 'undefined' ||
    typeof document.startViewTransition !== 'function' ||
    prefersReducedMotion()
  ) {
    update()
    return false
  }
  try {
    activeTransition?.skipTransition?.()
  } catch {
    // ignore skipped/finished transition errors
  }
  try {
    const transition = document.startViewTransition(() => {
      update()
    })
    activeTransition = transition
    transition.finished?.catch(() => {}).finally(() => {
      if (activeTransition === transition) activeTransition = null
    })
    transition.ready?.catch(() => {})
    transition.updateCallbackDone?.catch(() => {})
    return true
  } catch {
    update()
    return false
  }
}

const prefetched = new Set()
const prefetchers = new Map()

/** Register a lazy chunk loader for a route prefix (e.g. '/forums'). */
export function registerPrefetch(prefix, loader) {
  prefetchers.set(prefix, loader)
}

/** Prefetch the lazy chunk for an internal href on hover or focus. */
export function prefetchHref(href) {
  if (typeof window === 'undefined' || !href) return
  try {
    const u = new URL(href, window.location.href)
    if (u.origin !== window.location.origin) return
    const path = stripBase(u.pathname)
    if (!path) return
    for (const [prefix, loader] of prefetchers) {
      if ((path === prefix || path.startsWith(`${prefix}/`)) && !prefetched.has(prefix)) {
        prefetched.add(prefix)
        Promise.resolve().then(loader).catch(() => prefetched.delete(prefix))
        return
      }
    }
  } catch {
    // ignore invalid URLs
  }
}

/** Where the browser is now, as parseRoute wants it. */
export const currentAddress = () =>
  typeof window === 'undefined' ? '/' : (stripBase(window.location.pathname) ?? '/') + window.location.hash

const listeners = new Set()
const notify = (meta) => listeners.forEach((fn) => fn(meta))

/** Calls fn after every move made by navigate(). Returns a function that stops it. */
export function subscribe(fn) {
  listeners.add(fn)
  return () => listeners.delete(fn)
}

/** Go to an address of the site without loading the page again. */
export function navigate(url, { replace = false } = {}) {
  if (typeof window === 'undefined') return
  const prevPath = window.location.pathname
  const u = new URL(url, window.location.href)
  window.history[replace ? 'replaceState' : 'pushState'](null, '', u.pathname + u.search + u.hash)
  notify({ samePath: u.pathname === prevPath })
}

/** Links to other pages of the site are followed here instead of loading the whole site again. Plain clicks only. */
export function followLinks(e) {
  if (typeof window === 'undefined') return
  if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return
  const a = e.target instanceof Element ? e.target.closest('a[href]') : null
  if (!a || (a.target && a.target !== '_self') || a.hasAttribute('download')) return
  const u = new URL(a.href, window.location.href)
  if (u.origin !== window.location.origin || stripBase(u.pathname) === null) return
  // The same page: the browser scrolls to the #anchor itself (and says so with popstate).
  if (u.pathname === window.location.pathname && u.search === window.location.search) return
  e.preventDefault()
  navigate(u.href)
}

/** An old address like /name/#/docs/key-rows becomes /name/docs/key-rows, so links made before the change still work. */
export function upgradeLegacyAddress() {
  if (typeof window === 'undefined') return
  const h = window.location.hash
  if (h.startsWith('#/')) window.history.replaceState(null, '', BASE + h.slice(1))
  // Every page has its own folder on the host (see pagesFallback in vite.config.js), which GitHub Pages serves with a
  // slash at the end: /name/docs/key-rows/. Showing /name/docs/key-rows keeps the address the same as the site's links.
  const { pathname, search, hash } = window.location
  if (pathname.length > 1 && pathname.endsWith('/') && pathname !== `${BASE}/`) {
    window.history.replaceState(null, '', pathname.replace(/\/+$/, '') + search + hash)
  }
}

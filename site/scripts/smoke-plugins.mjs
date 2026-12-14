// The Plugins part of the smoke test. Called from smoke.mjs with the same Vite server.
//   - the snapshot is made from the registry files the real generator writes (the sample the app's tests read), through
//     a fetch that never touches the network, and a registry that cannot be used makes an "unavailable" snapshot, not an error
//   - search, the permission sentence and the install link behave as the app's
//   - every plugin has a page with its own link preview, and a build without the registry has none and still works
//   - the pages render in every state, and the install button is the exact link the app reads
import assert from 'node:assert/strict'
import { mkdtemp, mkdir, readFile, rm, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { createElement as h } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { buildSnapshot, cleanEntry, DEFAULT_REGISTRY, RegistryError, unavailable } from './plugins.mjs'
import { collectPages, renderPage } from './social.mjs'

const here = (p) => fileURLToPath(new URL(p, import.meta.url))
const SAMPLE = here('../../app/src/test/resources/registry/data/')
const BASE = 'https://registry.test/data/'

/** A fetch that serves the sample registry, with `change(path, text)` able to alter or hide a file. */
function sampleFetch(change = (path, text) => text) {
  const asked = []
  const fetch = async (url) => {
    assert.ok(url.startsWith(BASE), `only the registry is asked for, not ${url}`)
    const path = url.slice(BASE.length)
    asked.push(path)
    let text
    try {
      text = await readFile(join(SAMPLE, path), 'utf8')
    } catch {
      return new Response('not found', { status: 404 })
    }
    const changed = change(path, text)
    return changed === null ? new Response('not found', { status: 404 }) : new Response(changed, { status: 200 })
  }
  return { fetch, asked }
}

const read = (files, name) => JSON.parse(files.get(name))
const TEMPLATE = '<!doctype html><html><head><title>WhatCode</title><meta name="description" content="x" /></head><body></body></html>'

export async function pluginsSmoke(server) {
  const lib = await server.ssrLoadModule('/src/plugins.js')
  const { parseRoute } = await server.ssrLoadModule('/src/route.js')
  const { PluginsView, PluginPage, PluginList, VersionList } = await server.ssrLoadModule('/src/components/Plugins.jsx')
  const { SECTIONS } = await server.ssrLoadModule('/src/components/SiteMenu.jsx')

  // ---- the snapshot
  const { fetch, asked } = sampleFetch()
  const now = () => new Date('2026-12-15T10:00:00Z')
  const files = await buildSnapshot({ base: BASE, fetch, now })
  const index = read(files, 'index.json')
  assert.equal(index.version, 1)
  assert.equal(index.available, true)
  assert.equal(index.generatedAt, '2026-12-15T10:00:00.000Z')
  assert.equal(index.plugins.length, 7, 'every plugin of the registry')
  assert.equal(index.permissions['editor.read'], 'Read open files')
  assert.deepEqual(index.plugins.map((p) => p.name.toLowerCase()), [...index.plugins.map((p) => p.name.toLowerCase())].sort((a, b) => a.localeCompare(b, 'en')), 'in the order of their names')
  assert.ok(files.has('versions/com.a.todo-lens.json'))
  assert.deepEqual(read(files, 'versions/com.a.todo-lens.json').versions.map((v) => v.tag), ['v2.0.0-beta.1', 'v1.2.0', 'v1.1.0'])
  assert.equal(files.size, 1 + 7, 'the index and one versions file for each plugin')
  assert.ok(asked.every((p) => !p.startsWith('search/')), 'the search files are not read: the site searches the entries itself')
  const todo = index.plugins.find((p) => p.id === 'com.a.todo-lens')
  assert.deepEqual(todo.permissions[0], { name: 'editor.read', scope: ['open'], strong: true, optional: false })
  assert.equal(index.plugins.find((p) => p.id === 'com.g.old-helper').stale, true)
  assert.equal(index.plugins.find((p) => p.id === 'com.d.git-blame').builds, true)

  // a registry that cannot be used is an error the build turns into an "unavailable" snapshot
  await assert.rejects(buildSnapshot({ base: BASE, fetch: async () => { throw new Error('offline') }, now }), RegistryError)
  await assert.rejects(buildSnapshot({ base: BASE, fetch: async () => new Response('', { status: 503 }), now }), /503/)
  await assert.rejects(buildSnapshot({ base: BASE, fetch: sampleFetch((p, t) => (p === 'index.json' ? '{"format": 2}' : t)).fetch, now }), /format/, 'a newer format is not guessed at')
  await assert.rejects(buildSnapshot({ base: BASE, fetch: sampleFetch((p, t) => (p === 'index.json' ? 'not json' : t)).fetch, now }), /JSON/)
  await assert.rejects(buildSnapshot({ base: BASE, fetch: sampleFetch((p, t) => (p === 'entries/0002.json' ? null : t)).fetch, now }), RegistryError)
  await assert.rejects(buildSnapshot({ base: 'http://insecure.test/', fetch, now }), /https/)
  await assert.rejects(
    buildSnapshot({ base: BASE, fetch: sampleFetch((p, t) => (p === 'index.json' ? t.replace('entries/0001.json', '../../etc/passwd') : t)).fetch, now }),
    /should not/,
    'a path outside the registry is never asked for',
  )
  await assert.rejects(buildSnapshot({ base: BASE, fetch: sampleFetch((p, t) => (p === 'index.json' ? ' '.repeat(600 * 1024) : t)).fetch, now }), RegistryError, 'a file over the cap')
  // one plugin whose versions cannot be read does not stop the rest
  const partial = await buildSnapshot({ base: BASE, fetch: sampleFetch((p, t) => (p === 'versions/com.b.word-count.json' ? null : t)).fetch, now })
  assert.equal(read(partial, 'index.json').plugins.length, 7)
  assert.ok(!partial.has('versions/com.b.word-count.json') && partial.has('versions/com.a.todo-lens.json'))
  // a plugin file with bad entries leaves those out, cleans the text and keeps the others
  const noisy = await buildSnapshot({
    base: BASE,
    fetch: sampleFetch((p, t) =>
      p === 'entries/0003.json'
        ? JSON.stringify({ format: 1, plugins: [JSON.parse(t).plugins[0], { id: 'Bad Id', name: 'x', repo: 'a/b' }, { id: 'com.x.y', name: '\u202eevil\u0000  name', repo: 'https://evil.test/x', tags: [] }, { id: 'com.x.z', name: 'Fine\u202e name', repo: 'x/z', tags: ['t'], permissions: [] }] })
        : t,
    ).fetch,
    now,
  })
  const kept = read(noisy, 'index.json').plugins.filter((p) => ['com.g.old-helper', 'com.x.y', 'com.x.z', 'Bad Id'].includes(p.id))
  assert.deepEqual(kept.map((p) => p.id).sort(), ['com.g.old-helper', 'com.x.z'], 'entries that do not fit are left out')
  assert.equal(kept.find((p) => p.id === 'com.x.z').name, 'Fine name', 'text that turns other text around is cleaned')
  assert.equal(cleanEntry(null), null)
  assert.equal(DEFAULT_REGISTRY, 'https://raw.githubusercontent.com/theforgottenmanofwild/whatcode-plugins/main/data/')
  assert.deepEqual(JSON.parse(unavailable('registry-unreachable', now)), { version: 1, available: false, reason: 'registry-unreachable', generatedAt: '2026-12-15T10:00:00.000Z' })

  // ---- the permission sentence and the install link
  assert.equal(lib.summaryOf(0, 0), 'It asks for no permissions.')
  assert.equal(lib.summaryOf(1, 0), 'It asks for 1 permission, none with a strong warning.')
  assert.equal(lib.summaryOf(3, 1), 'It asks for 3 permissions, 1 with a strong warning.')
  assert.equal(lib.summaryOf(3, 2), 'It asks for 3 permissions, 2 with a strong warning.')
  const registry = lib.indexPlugins(index)
  assert.equal(lib.entrySummary(registry.byId.get('com.a.todo-lens')), 'It asks for 2 permissions, 1 with a strong warning.')
  assert.equal(lib.entrySummary(registry.byId.get('com.g.old-helper')), 'It asks for no permissions.')
  const built = { builds: true, permissions: [{ name: 'ui.commands', scope: [], strong: false }] }
  assert.equal(lib.entrySummary(built), 'It asks for 2 permissions, 1 with a strong warning.', 'a plugin built on the device runs commands')
  assert.equal(lib.permissionLines(built, registry.titles)[0].strong, true, 'strong ones first')
  assert.equal(lib.installLink('a/todo-lens'), 'whatcode://plugin/install?repo=a%2Ftodo-lens')
  assert.equal(lib.pluginPath('com.a.todo-lens'), '/plugins/com.a.todo-lens')
  assert.throws(() => lib.indexPlugins({ version: 2, plugins: [] }))

  // ---- searching
  const ids = (q) => lib.searchPlugins(registry.plugins, q).map((p) => p.id)
  assert.equal(ids('').length, 7, 'no words: every plugin')
  assert.deepEqual(ids('todo'), ['com.e.todo-board', 'com.a.todo-lens'], 'a word in the name counts most; then the order of names')
  assert.deepEqual(ids('todo len'), ['com.a.todo-lens'], 'every word must match, and a word typed so far matches a start')
  assert.deepEqual(ids('THEME'), ['com.c.night-theme'])
  assert.deepEqual(ids('ana'), ['com.a.todo-lens'], 'the author')
  assert.deepEqual(ids('日本'), ['com.f.kanji-tools'], 'words of any script')
  assert.deepEqual(ids('zzzz'), [])
  assert.equal(ids('a').length, 7, 'one letter is too vague to narrow the list')
  assert.deepEqual(lib.queryWords('Todo  todo, lens!'), ['todo', 'lens'])
  assert.deepEqual(lib.versionMarks({ tag: 'v2', prerelease: true, release: true, date: '2026-12-01' }, 'v1'), ['pre-release', '2026-12-01'])
  assert.deepEqual(lib.versionMarks({ tag: 'v1', release: false }, 'v1'), ['newest', 'tag'])

  // ---- the address
  assert.deepEqual(parseRoute('/plugins'), { page: 'plugins', slug: null, anchor: '' })
  assert.deepEqual(parseRoute('/plugins/'), { page: 'plugins', slug: null, anchor: '' })
  assert.deepEqual(parseRoute('/plugins/com.a.todo-lens'), { page: 'plugins', slug: 'com.a.todo-lens', anchor: '' })
  assert.equal(parseRoute('/plugins/a/b').page, 'missing')
  assert.ok(SECTIONS.some((s) => s.page === 'plugins' && s.path === '/plugins'), 'the menu lists Plugins')

  // ---- the link previews
  const dir = await mkdtemp(join(tmpdir(), 'plugins-smoke-'))
  try {
    const put = async (name, text) => {
      await mkdir(join(dir, 'plugin-data'), { recursive: true })
      await writeFile(join(dir, 'plugin-data', name), text)
    }
    const pagesFrom = (file) => collectPages({ docsDir: here('../../docs'), discussionsFile: join(dir, 'none.json'), sourceFile: join(dir, 'none.json'), pluginsFile: file })
    const file = join(dir, 'plugin-data', 'index.json')

    await put('index.json', files.get('index.json'))
    const pages = pagesFrom(file)
    const mine = pages.filter((p) => p.parts?.[0] === 'plugins')
    assert.equal(mine.length, 1 + 7, 'the list and one page for each plugin')
    assert.deepEqual(mine[0].parts, ['plugins'])
    const lens = pages.find((p) => p.path === '/plugins/com.a.todo-lens')
    assert.equal(lens.title, 'Todo Lens plugin')
    assert.match(lens.description, /^Finds TODO comments in the open file\. Version 1\.2\.0 by Ana\. It asks for 2 permissions, 1 with a strong warning\.$/)
    assert.notEqual(parseRoute(lens.path).page, 'missing')
    assert.equal(new Set(pages.map((p) => p.path)).size, pages.length, 'every address once')
    for (const p of mine) assert.ok(p.description.length <= 201, `${p.path} has a description that fits`)

    const html = renderPage(TEMPLATE, lens, { siteUrl: 'https://owner.github.io/name' })
    assert.match(html, /<title>Todo Lens plugin · WhatCode<\/title>/)
    assert.match(html, /<meta property="og:title" content="Todo Lens plugin" \/>/)
    assert.match(html, /<meta property="og:url" content="https:\/\/owner\.github\.io\/name\/plugins\/com\.a\.todo-lens\/" \/>/)
    assert.match(html, /<meta property="og:description" content="Finds TODO comments in the open file\. Version 1\.2\.0 by Ana\./)
    assert.match(html, /<meta name="twitter:card" content="summary" \/>/)
    assert.match(html, /<meta name="twitter:title" content="Todo Lens plugin" \/>/)
    assert.match(html, /<meta name="twitter:description" content="Finds TODO comments/)
    assert.match(html, /<meta name="twitter:image" content="https:\/\/owner\.github\.io\/name\/social-card\.png" \/>/)

    // a registry that was not reachable at build time: no plugin pages, no error, the list page still has its preview
    await put('index.json', unavailable('registry-unreachable'))
    const none = pagesFrom(file).filter((p) => p.parts?.[0] === 'plugins')
    assert.deepEqual(none.map((p) => p.path), ['/plugins'])
    await rm(join(dir, 'plugin-data'), { recursive: true })
    assert.deepEqual(pagesFrom(file).filter((p) => p.parts?.[0] === 'plugins').map((p) => p.path), ['/plugins'], 'no snapshot at all')
    await put('index.json', '{ not json')
    assert.deepEqual(pagesFrom(file).filter((p) => p.parts?.[0] === 'plugins').map((p) => p.path), ['/plugins'], 'an unreadable snapshot')
    // an id that could point outside the site is never made a page
    await put('index.json', JSON.stringify({ ...JSON.parse(files.get('index.json')), plugins: [{ ...todo, id: '../../evil' }, todo] }))
    assert.deepEqual(pagesFrom(file).filter((p) => p.parts?.[0] === 'plugins').map((p) => p.path), ['/plugins', '/plugins/com.a.todo-lens'])
  } finally {
    await rm(dir, { recursive: true, force: true })
  }

  // ---- the pages
  const route = { page: 'plugins', slug: null }
  const view = (state) => renderToStaticMarkup(h(PluginsView, { state }))
  assert.match(view({ status: 'loading' }), /Loading/)
  assert.match(view({ status: 'unavailable', reason: 'registry-unreachable' }), /could not be read when this copy of the site was built/)
  assert.match(view({ status: 'unavailable', reason: 'other' }), /not available in this copy/)
  assert.match(view({ status: 'error', reason: 'missing' }), /was not found/)
  assert.match(view({ status: 'error', reason: 'x' }), /could not be loaded/)

  const list = renderToStaticMarkup(h(PluginList, { registry }))
  assert.match(list, /<h1>Plugins<\/h1>/)
  assert.match(list, /7 of 7 plugins/)
  assert.match(list, /href="\/plugins\/com\.a\.todo-lens"/)
  assert.match(list, /<label[^>]*>Search plugins<\/label>/)
  assert.match(list, /Not checked lately/, 'a plugin that could not be checked says so')
  assert.match(list, /It asks for 2 permissions, 1 with a strong warning\./)
  const searched = renderToStaticMarkup(h(PluginList, { registry, initialQuery: 'todo' }))
  assert.match(searched, /2 of 7 plugins/)
  assert.match(searched, /<mark>Todo<\/mark> Lens/, 'what matched is marked')
  assert.ok(!searched.includes('Night Theme'))
  assert.match(renderToStaticMarkup(h(PluginList, { registry, initialQuery: 'zzzz' })), /No plugin matches/)
  assert.match(renderToStaticMarkup(h(PluginList, { registry: { ...registry, plugins: [] } })), /no plugins yet/)

  const page = (id, versions = { status: 'loading' }) => renderToStaticMarkup(h(PluginPage, { registry, id, versions }))
  const detail = page('com.a.todo-lens', { status: 'ready', data: read(files, 'versions/com.a.todo-lens.json').versions })
  assert.match(detail, /<h1>Todo Lens<\/h1>/)
  assert.match(detail, /href="whatcode:\/\/plugin\/install\?repo=a%2Ftodo-lens"/, 'the button is the link the app reads')
  assert.match(detail, /Open in WhatCode to review and install/)
  assert.match(detail, /Nothing is installed until\s+you press Install there/)
  assert.match(detail, /<strong>Read open files: open<\/strong>/, 'a strong permission is bold and first')
  assert.match(detail, /Add commands/)
  assert.match(detail, /<code>v2\.0\.0-beta\.1<\/code>/)
  assert.match(detail, /pre-release/)
  assert.match(detail, /newest/)
  assert.match(detail, /href="https:\/\/github\.com\/a\/todo-lens"/)
  assert.match(page('com.a.todo-lens'), /Looking for versions/)
  assert.match(page('com.a.todo-lens', { status: 'error' }), /could not be loaded/)
  assert.match(page('com.g.old-helper', { status: 'ready', data: [] }), /could not be read at the last check/)
  assert.match(page('com.d.git-blame', { status: 'ready', data: [] }), /built on your phone/)
  assert.match(page('com.nope.x'), /Plugin not found/)
  assert.match(renderToStaticMarkup(h(VersionList, { versions: [], newest: null })), /no releases or tags/)
  const hostile = lib.indexPlugins({ version: 1, plugins: [{ ...todo, name: '<img src=x onerror=alert(1)>', description: '<script>alert(1)</script>' }] })
  const escaped = renderToStaticMarkup(h(PluginPage, { registry: hostile, id: todo.id, versions: { status: 'ready', data: [] } }))
  assert.ok(!escaped.includes('<script>') && !escaped.includes('<img'), 'text from the list is text, never markup')
}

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
import { buildSnapshot, cleanContributors, cleanEntry, DEFAULT_REGISTRY, githubFetch, readDetails, RegistryError, releasesMarkdown, unavailable } from './plugins.mjs'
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
  const { resolveLink, hasHidden } = await server.ssrLoadModule('/src/components/PluginMarkdown.jsx')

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

  // ---- readmes, changelogs and contributors, copied from each plugin's repository
  assert.ok(![...files.keys()].some((k) => k.startsWith('details/')), 'with no repository fetch given, no details are read')
  const repoOf = (id) => index.plugins.find((p) => p.id === id).repo
  const RAW = 'https://raw.githubusercontent.com/'
  const API = 'https://api.github.com/repos/'
  const todoRepo = repoOf('com.a.todo-lens')
  const countRepo = repoOf('com.b.word-count')
  const themeRepo = repoOf('com.c.night-theme')
  const oldRepo = repoOf('com.g.old-helper')
  const repoAsked = []
  const repoFetch = async (url) => {
    repoAsked.push(url)
    const json = (data) => new Response(JSON.stringify(data), { status: 200 })
    const text = (t) => new Response(t, { status: 200 })
    if (url.startsWith(`${RAW}${oldRepo}/`) || url.startsWith(`${API}${oldRepo}/`)) throw new Error('offline')
    // the readme of the todo plugin is only on the default branch; its notes are in the releases
    if (url === `${RAW}${todoRepo}/HEAD/README.md`) return text('\uFEFF# Todo Lens\r\n\r\nMarks every TODO.\u0000\r\n\r\n')
    if (url === `${API}${todoRepo}/releases?per_page=30`) {
      return json([
        { tag_name: 'v2.0.0', published_at: '2026-12-01T10:00:00Z', body: 'Big release', draft: false },
        { tag_name: 'v1.9.0', body: 'Draft notes', draft: true },
        { tag_name: 'v1.0.0', body: '   ', draft: false },
        { tag_name: 'bad tag', body: 'x', draft: false },
      ])
    }
    if (url === `${API}${todoRepo}/contributors?per_page=100`) {
      return json([
        { login: 'ana', type: 'User', contributions: 42 },
        { login: 'dependabot[bot]', type: 'Bot', contributions: 9 },
        { login: 'bo', type: 'User', contributions: 1 },
        { login: '../evil', type: 'User', contributions: 3 },
      ])
    }
    // a changelog file is used when there is one, and the releases are then not asked for
    if (url === `${RAW}${countRepo}/refs/tags/${index.plugins.find((p) => p.id === 'com.b.word-count').tag}/CHANGELOG.md`) return text('## 1.0.0\n\n- First')
    if (url === `${RAW}${themeRepo}/HEAD/README.md` || url.startsWith(`${RAW}${themeRepo}/refs/tags/`) && url.endsWith('/README.md')) return text('line of text\n'.repeat(30_000))
    return new Response('not found', { status: 404 })
  }
  const withDetails = await buildSnapshot({ base: BASE, fetch: sampleFetch().fetch, repoFetch, now })
  const d = read(withDetails, 'details/com.a.todo-lens.json')
  assert.equal(d.readme, '# Todo Lens\n\nMarks every TODO.', 'one kind of line end, no control characters, trimmed')
  assert.equal(d.ref, todo.tag)
  assert.equal(d.changelogFrom, 'releases')
  assert.equal(d.changelog, '## v2.0.0 (2026-12-01)\n\nBig release', 'drafts, empty notes and bad tags are left out')
  assert.deepEqual(d.contributors, [{ login: 'ana', commits: 42 }, { login: 'bo', commits: 1 }], 'no bots, no names that are not GitHub names')
  const tagFirst = repoAsked.findIndex((u) => u === `${RAW}${todoRepo}/refs/tags/${todo.tag}/README.md`)
  assert.ok(tagFirst >= 0 && tagFirst < repoAsked.indexOf(`${RAW}${todoRepo}/HEAD/README.md`), 'the tag of the newest version is read first, then the default branch')
  const counted = read(withDetails, 'details/com.b.word-count.json')
  assert.equal(counted.changelogFrom, 'file')
  assert.equal(counted.changelog, '## 1.0.0\n\n- First')
  assert.equal(counted.readme, null, 'no readme is null, not an error')
  assert.ok(!repoAsked.includes(`${API}${countRepo}/releases?per_page=30`), 'release notes are only the fallback')
  const long = read(withDetails, 'details/com.c.night-theme.json')
  assert.equal(long.readmeTruncated, true)
  assert.ok(new TextEncoder().encode(long.readme).length <= 100 * 1024, 'a long readme is cut')
  assert.ok(long.readme.endsWith('line of text'), 'and cut at the end of a line')
  assert.ok(!withDetails.has('details/com.g.old-helper.json'), 'a repository that cannot be reached has no details file')
  assert.equal(await readDetails(async () => { throw new Error('offline') }, todo), null)
  assert.equal(read(withDetails, 'index.json').plugins.length, 7, 'the rest of the registry is unaffected')
  assert.equal(releasesMarkdown([{ tag_name: 'v1', body: 'x' }]), '## v1\n\nx')
  assert.deepEqual(cleanContributors([{ login: 'a-b', contributions: -1 }, null, { login: 5 }]), [{ login: 'a-b', commits: 0 }])
  // the token only ever goes to the API
  const sent = []
  const guarded = githubFetch('SECRET', async (url, init) => (sent.push([url, init.headers]), new Response('[]')))
  await guarded('https://raw.githubusercontent.com/a/b/HEAD/README.md')
  await guarded('https://api.github.com/repos/a/b/contributors')
  assert.equal(sent[0][1].Authorization, undefined, 'no token to raw.githubusercontent.com')
  assert.equal(sent[1][1].Authorization, 'Bearer SECRET')
  assert.equal(githubFetch('', async (url, init) => (sent.push([url, init.headers]), new Response('[]')))('https://api.github.com/x') instanceof Promise, true)
  assert.equal(sent.at(-1)[1].Authorization, undefined, 'no token, no header')

  // ---- a readme from outside is shown safely
  assert.deepEqual(resolveLink('#usage', 'a/b', 'v1'), { kind: 'anchor', href: '#usage' })
  assert.deepEqual(resolveLink('https://example.test/x', 'a/b', 'v1'), { kind: 'external', href: 'https://example.test/x' })
  assert.deepEqual(resolveLink('docs/guide.md#top', 'a/b', 'v1.2'), { kind: 'external', href: 'https://github.com/a/b/blob/v1.2/docs/guide.md' })
  assert.deepEqual(resolveLink('../../x/y', 'a/b', null), { kind: 'external', href: 'https://github.com/a/b/blob/HEAD/x/y' }, 'a link cannot climb out of the repository')
  for (const bad of ['javascript:alert(1)', 'data:text/html,x', '//evil.test/x', 'vbscript:x', '']) assert.equal(resolveLink(bad, 'a/b', null).kind, 'none', bad)
  assert.equal(hasHidden('Hello'), false)
  assert.equal(hasHidden('![shot](a.png)'), true)
  assert.equal(hasHidden('<img src="a.png">'), true)
  const tops = lib.topTags([{ tags: ['A', 'b'] }, { tags: ['a'] }, { tags: ['c', 'c'] }], 2)
  assert.deepEqual(tops, [{ tag: 'a', count: 2 }, { tag: 'b', count: 1 }], 'most used first, then by name, a tag counted once per plugin')
  assert.equal(lib.hueOf('com.a.todo-lens'), lib.hueOf('com.a.todo-lens'))
  assert.ok(lib.hueOf('com.a.todo-lens') >= 0 && lib.hueOf('com.a.todo-lens') < 360)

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

  const page = (id, versions = { status: 'loading' }, extra = {}) => renderToStaticMarkup(h(PluginPage, { registry, id, versions, initialTab: 'versions', ...extra }))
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

  // the tabs: the readme first, then the changelog, the contributors and the versions
  const ready = {
    status: 'ready',
    data: {
      ref: 'v1.2.0',
      readme: '# Todo Lens\n\nMarks TODO.\n\n![shot](shot.png)\n\n[Guide](docs/guide.md) [Evil](javascript:alert(1)) <script>alert(1)</script>\n\n| a | b |\n|---|---|\n| 1 | 2 |',
      readmeTruncated: false,
      changelog: '## 1.2.0\n\n- Fixed it',
      changelogFrom: 'releases',
      changelogTruncated: true,
      contributors: [{ login: 'ana', commits: 42 }, { login: 'bo', commits: 1 }, { login: 'cy', commits: 0 }],
    },
  }
  const first = renderToStaticMarkup(h(PluginPage, { registry, id: 'com.a.todo-lens', versions: { status: 'loading' }, details: ready }))
  assert.match(first, /role="tablist"/)
  assert.match(first, /id="plugin-tab-readme"[^>]*aria-selected="true"|aria-selected="true"[^>]*id="plugin-tab-readme"/, 'the readme is open first')
  assert.match(first, /role="tabpanel"/)
  assert.match(first, /<h3 id="readme-todo-lens">Todo Lens<\/h3>/, 'headings are made smaller and given addresses of their own')
  assert.match(first, /href="https:\/\/github\.com\/a\/todo-lens\/blob\/v1\.2\.0\/docs\/guide\.md"/, 'a link to a file goes to it on GitHub, at that version')
  assert.match(first, /<div class="table-wrap"/)
  assert.match(first, /<em class="md-image-alt">shot<\/em>/, 'a picture is shown as its description, never loaded')
  assert.match(first, /Pictures and HTML are not shown here/)
  assert.ok(!first.includes('javascript:') && !first.includes('<script') && !first.includes('<img'), 'nothing from a readme can run or load')
  assert.match(first, /<span>Evil<\/span>/, 'a link that is not a web link is plain text')
  const notes = page('com.a.todo-lens', undefined, { details: ready, initialTab: 'changelog' })
  assert.match(notes, /Fixed it/)
  assert.match(notes, /From the releases of the plugin/)
  assert.match(notes, /The rest is left out because it is long/)
  const people = page('com.a.todo-lens', undefined, { details: ready, initialTab: 'contributors' })
  assert.match(people, /href="https:\/\/github\.com\/ana"/)
  assert.match(people, /42 commits/)
  assert.match(people, />1 commit</)
  assert.ok(!/cy[^<]*<\/a><span[^>]*>0 commit/.test(people), 'no count is shown when it is not known')
  assert.match(page('com.a.todo-lens', undefined, { initialTab: 'readme' }), /Loading the readme/)
  assert.match(page('com.a.todo-lens', undefined, { details: { status: 'error' }, initialTab: 'readme' }), /readme was not copied[\s\S]*Read it on GitHub/)
  assert.match(page('com.a.todo-lens', undefined, { details: { status: 'ready', data: { ...ready.data, readme: null } }, initialTab: 'readme' }), /has no readme/)
  assert.match(page('com.a.todo-lens', undefined, { details: { status: 'ready', data: { ...ready.data, changelog: null } }, initialTab: 'changelog' }), /no changelog or release notes/)
  assert.match(page('com.a.todo-lens', undefined, { details: { status: 'ready', data: { ...ready.data, contributors: [] } }, initialTab: 'contributors' }), /No contributors could be read/)
  assert.match(page('com.a.todo-lens', undefined, { initialTab: 'nonsense' }), /Looking for versions|Loading the readme/, 'an unknown tab opens the readme')
  assert.match(first, /<h2>Source<\/h2>[\s\S]*\/releases[\s\S]*\/issues/, 'links to the releases and the issues')
  assert.match(renderToStaticMarkup(h(PluginList, { registry })), /class="plugin-icon"/)
  assert.match(renderToStaticMarkup(h(PluginList, { registry })), /Strong warning/, 'a plugin with a strong permission says so in the list')
  assert.match(renderToStaticMarkup(h(PluginList, { registry })), /aria-label="Popular tags"/)
  assert.match(page('com.nope.x'), /Plugin not found/)
  assert.match(renderToStaticMarkup(h(VersionList, { versions: [], newest: null })), /no releases or tags/)
  const hostile = lib.indexPlugins({ version: 1, plugins: [{ ...todo, name: '<img src=x onerror=alert(1)>', description: '<script>alert(1)</script>' }] })
  const escaped = renderToStaticMarkup(h(PluginPage, { registry: hostile, id: todo.id, versions: { status: 'ready', data: [] } }))
  assert.ok(!escaped.includes('<script>') && !escaped.includes('<img'), 'text from the list is text, never markup')
}

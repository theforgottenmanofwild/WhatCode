import { to } from '../base.js'
import { useDeferredValue, useEffect, useMemo, useState } from 'react'
import { DISCORD_URL, PLUGIN_REGISTRY_REPO_URL } from '../config.js'
import { entrySummary, hueOf, installLink, permissionLines, pluginPath, queryWords, repoUrl, searchPlugins, topTags, versionMarks } from '../plugins.js'
import { useDetails, usePlugins, useVersions } from '../usePlugins.js'
import PluginMarkdown, { hasHidden } from './PluginMarkdown.jsx'

const PAGE = 20
// What was typed survives opening a plugin and pressing Back.
let remembered = ''

const UNAVAILABLE = {
  'registry-unreachable': 'The list of plugins could not be read when this copy of the site was built.',
}

const when = (iso) => {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleString('en', { dateStyle: 'medium', timeStyle: 'short' })
}

function useTitle(text) {
  useEffect(() => {
    document.title = text
  }, [text])
}

function Mark({ text, words }) {
  if (!words.length) return text
  const escaped = words.map((w) => w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).sort((a, b) => b.length - a.length)
  return text.split(new RegExp(`(\\b(?:${escaped.join('|')}))`, 'gi')).map((part, i) => (i % 2 ? <mark key={i}>{part}</mark> : part))
}

const byline = (p) => [p.author, `version ${p.version}`].filter(Boolean).join(' · ')

function Note({ registry }) {
  if (!registry.generatedAt) return null
  return (
    <p className="forum-note">
      This list is copied from the public plugin list whenever this site is built, which is every few hours. Last copied{' '}
      <time dateTime={registry.generatedAt}>{when(registry.generatedAt)}</time>. A plugin added since then shows up after the next copy.
    </p>
  )
}

/** The plugin's first letter on a color made from its id, as its icon. */
function Monogram({ plugin, large = false }) {
  const letter = [...plugin.name][0]?.toUpperCase() ?? '?'
  return (
    <span className={large ? 'plugin-icon plugin-icon-lg' : 'plugin-icon'} style={{ '--hue': hueOf(plugin.id) }} aria-hidden="true">
      {letter}
    </span>
  )
}

const hasStrong = (plugin) => plugin.permissions.some((p) => p.strong)

function Card({ plugin, words }) {
  return (
    <li className="plugin-card">
      <Monogram plugin={plugin} />
      <div className="plugin-card-body">
        <h3>
          <a href={to(pluginPath(plugin.id))}>
            <Mark text={plugin.name} words={words} />
          </a>
          {plugin.stale && <span className="pill pill-pin">Not checked lately</span>}
        </h3>
        <p className="muted plugin-by">{byline(plugin)}</p>
        {plugin.description && (
          <p className="plugin-desc">
            <Mark text={plugin.description} words={words} />
          </p>
        )}
        <p className="muted plugin-asks">
          {entrySummary(plugin)}
          {hasStrong(plugin) && <span className="pill pill-pin plugin-strong">Strong warning</span>}
        </p>
        {plugin.tags.length > 0 && (
          <p className="plugin-tags">
            {plugin.tags.map((t) => (
              <span className="chip" key={t}>{t}</span>
            ))}
          </p>
        )}
      </div>
    </li>
  )
}

export function PluginList({ registry, initialQuery = '' }) {
  useTitle('Plugins - WhatCode')
  const [query, setQuery] = useState(initialQuery || remembered)
  const [shown, setShown] = useState(PAGE)
  const deferred = useDeferredValue(query)
  const words = useMemo(() => queryWords(deferred), [deferred])
  const found = useMemo(() => searchPlugins(registry.plugins, deferred), [registry, deferred])
  const tags = useMemo(() => topTags(registry.plugins), [registry])
  useEffect(() => {
    remembered = query
  }, [query])
  useEffect(() => setShown(PAGE), [deferred])

  return (
    <section className="forums plugins">
      <h1>Plugins</h1>
      <p className="lede">
        Plugins add commands, panels, themes and more to WhatCode. Search the public list, see what a plugin asks for, and open it in the
        app, where you review every permission before anything is installed.
      </p>
      <div className="plugin-search">
        <label htmlFor="plugin-query" className="sr-only">Search plugins</label>
        <input
          id="plugin-query"
          type="search"
          value={query}
          placeholder="Search plugins by name, tag or author"
          autoComplete="off"
          spellCheck="false"
          onChange={(e) => setQuery(e.target.value)}
        />
      </div>
      {tags.length > 0 && (
        <div className="plugin-topics" role="group" aria-label="Popular tags">
          {tags.map(({ tag, count }) => (
            <button
              type="button"
              key={tag}
              className="chip chip-button"
              aria-pressed={deferred.trim().toLowerCase() === tag}
              onClick={() => setQuery(deferred.trim().toLowerCase() === tag ? '' : tag)}
            >
              {tag} <span className="muted">{count}</span>
            </button>
          ))}
        </div>
      )}
      <p className="muted" role="status" aria-live="polite">
        {registry.plugins.length === 0
          ? 'The list has no plugins yet.'
          : found.length === 0
            ? 'No plugin matches. Try other words.'
            : `${found.length.toLocaleString('en')} of ${registry.plugins.length.toLocaleString('en')} ${registry.plugins.length === 1 ? 'plugin' : 'plugins'}`}
      </p>
      {found.length > 0 && (
        <ul className="plugin-list">
          {found.slice(0, shown).map((p) => (
            <Card key={p.id} plugin={p} words={words} />
          ))}
        </ul>
      )}
      {found.length > shown && (
        <p>
          <button type="button" className="textbtn" onClick={() => setShown((n) => n + PAGE)}>
            Show more ({(found.length - shown).toLocaleString('en')} left)
          </button>
        </p>
      )}
      <Note registry={registry} />
      <p className="muted">
        Want your plugin here? Add its GitHub address to{' '}
        <a href={PLUGIN_REGISTRY_REPO_URL} target="_blank" rel="noopener noreferrer">the plugin list's repository</a> with a pull request.
        It appears here after the next build.
      </p>
    </section>
  )
}

/** The versions of a plugin, newest first, each with what it is (newest, pre-release, a tag with no release) and its date. */
export function VersionList({ versions, newest }) {
  if (versions.length === 0) return <p className="muted">The list has no releases or tags for it.</p>
  return (
    <ul className="plugin-versions">
      {versions.map((v) => (
        <li key={v.tag}>
          <code>{v.tag}</code>
          {versionMarks(v, newest).map((m) => (
            <span className="chip" key={m}>{m}</span>
          ))}
        </li>
      ))}
    </ul>
  )
}

function Versions({ plugin, state }) {
  if (state.status === 'loading') return <p className="state" role="status">Looking for versions…</p>
  if (state.status === 'error') return <p className="muted">The versions of this plugin could not be loaded.</p>
  return (
    <>
      <VersionList versions={state.data} newest={plugin.tag} />
      <p className="muted">Opening a link here always takes the newest version. In the app you can choose an older one.</p>
    </>
  )
}

const TABS = [
  ['readme', 'Readme'],
  ['changelog', 'Changelog'],
  ['contributors', 'Contributors'],
  ['versions', 'Versions'],
]

function Tabs({ tab, onTab }) {
  const move = (e) => {
    const at = TABS.findIndex(([key]) => key === tab)
    const next = { ArrowRight: at + 1, ArrowLeft: at - 1, Home: 0, End: TABS.length - 1 }[e.key]
    if (next === undefined) return
    e.preventDefault()
    const key = TABS[(next + TABS.length) % TABS.length][0]
    onTab(key)
    document.getElementById(`plugin-tab-${key}`)?.focus()
  }
  return (
    <div className="plugin-tabs" role="tablist" aria-label="About this plugin" onKeyDown={move}>
      {TABS.map(([key, label]) => (
        <button
          type="button"
          role="tab"
          key={key}
          id={`plugin-tab-${key}`}
          aria-selected={tab === key}
          aria-controls="plugin-panel"
          tabIndex={tab === key ? 0 : -1}
          className="plugin-tab"
          onClick={() => onTab(key)}
        >
          {label}
        </button>
      ))}
    </div>
  )
}

/** A readme or a changelog: loading, not there, or the text with a note about what is left out. */
function About({ plugin, state, part }) {
  const noun = part === 'readme' ? 'readme' : 'changelog'
  if (state.status === 'loading') return <p className="state" role="status">Loading the {noun}…</p>
  if (state.status === 'error') {
    return (
      <p className="muted">
        The {noun} was not copied when this copy of the site was built. <a href={repoUrl(plugin.repo)} target="_blank" rel="noopener noreferrer">Read it on GitHub</a>.
      </p>
    )
  }
  const { data } = state
  const text = data[part]
  if (!text) return <p className="muted">{part === 'readme' ? 'This plugin has no readme.' : 'This plugin has no changelog or release notes.'}</p>
  const cut = part === 'readme' ? data.readmeTruncated : data.changelogTruncated
  return (
    <>
      {part === 'changelog' && data.changelogFrom === 'releases' && <p className="muted">From the releases of the plugin's repository.</p>}
      <PluginMarkdown repo={plugin.repo} tag={data.ref} prefix={`${part}-`}>{text}</PluginMarkdown>
      {(cut || hasHidden(text)) && (
        <p className="muted plugin-md-note">
          {cut && 'The rest is left out because it is long. '}
          {hasHidden(text) && 'Pictures and HTML are not shown here. '}
          <a href={repoUrl(plugin.repo)} target="_blank" rel="noopener noreferrer">See it on GitHub</a>.
        </p>
      )}
    </>
  )
}

function Contributors({ plugin, state }) {
  if (state.status === 'loading') return <p className="state" role="status">Loading the contributors…</p>
  if (state.status === 'error') {
    return (
      <p className="muted">
        The contributors were not copied when this copy of the site was built. <a href={`${repoUrl(plugin.repo)}/graphs/contributors`} target="_blank" rel="noopener noreferrer">See them on GitHub</a>.
      </p>
    )
  }
  const people = state.data.contributors
  if (people.length === 0) return <p className="muted">No contributors could be read for this plugin.</p>
  return (
    <ul className="plugin-people">
      {people.map((c) => (
        <li key={c.login}>
          <span className="plugin-icon plugin-icon-sm" style={{ '--hue': hueOf(c.login) }} aria-hidden="true">{c.login[0].toUpperCase()}</span>
          <span className="plugin-person">
            <a href={`https://github.com/${c.login}`} target="_blank" rel="noopener noreferrer">{c.login}</a>
            {c.commits > 0 && <span className="muted">{c.commits.toLocaleString('en')} {c.commits === 1 ? 'commit' : 'commits'}</span>}
          </span>
        </li>
      ))}
    </ul>
  )
}

export function PluginPage({ registry, id, versions, details = { status: 'loading' }, initialTab = 'readme' }) {
  const plugin = registry.byId.get(id)
  const [tab, setTab] = useState(TABS.some(([key]) => key === initialTab) ? initialTab : 'readme')
  useTitle(plugin ? `${plugin.name} plugin - WhatCode` : 'Plugin not found - WhatCode')
  if (!plugin) {
    return (
      <section className="forum-missing">
        <h1>Plugin not found</h1>
        <p>
          There is no plugin with that name in this copy of the list. <a href={to('/plugins')}>Search the plugins</a>.
        </p>
      </section>
    )
  }
  const lines = permissionLines(plugin, registry.titles)
  const repo = repoUrl(plugin.repo)
  return (
    <section className="forums plugin-page">
      <p className="plugin-back">
        <a href={to('/plugins')}>‹ All plugins</a>
      </p>

      <header className="plugin-head">
        <Monogram plugin={plugin} large />
        <div className="plugin-head-text">
          <h1>{plugin.name}</h1>
          <p className="muted">{byline(plugin)}</p>
          {plugin.description && <p className="lede">{plugin.description}</p>}
          {plugin.tags.length > 0 && (
            <p className="plugin-tags">
              {plugin.tags.map((t) => (
                <span className="chip" key={t}>{t}</span>
              ))}
            </p>
          )}
        </div>
      </header>
      {plugin.stale && (
        <p className="state">This plugin's repository could not be read at the last check, so what is shown may be out of date.</p>
      )}

      <div className="plugin-install">
        <a className="btn" href={installLink(plugin.repo)} rel="nofollow">Open in WhatCode to review and install</a>
        <p className="muted">
          This opens WhatCode on an Android phone with the app installed, on the review of the newest version. Nothing is installed until
          you press Install there. No app yet? <a href={to('/download')}>Download WhatCode</a>.
        </p>
      </div>

      <div className="plugin-layout">
        <div className="plugin-main">
          <Tabs tab={tab} onTab={setTab} />
          <div className="plugin-panel" role="tabpanel" id="plugin-panel" aria-labelledby={`plugin-tab-${tab}`} tabIndex={0}>
            {tab === 'readme' && <About plugin={plugin} state={details} part="readme" />}
            {tab === 'changelog' && <About plugin={plugin} state={details} part="changelog" />}
            {tab === 'contributors' && <Contributors plugin={plugin} state={details} />}
            {tab === 'versions' && <Versions plugin={plugin} state={versions} />}
          </div>
        </div>

        <aside className="plugin-side">
          <section className="plugin-box">
            <h2>What it asks for</h2>
            <p>{entrySummary(plugin)}</p>
            {lines.length > 0 && (
              <ul className="plugin-perms">
                {lines.map((l) => (
                  <li key={l.text} className={l.strong ? 'strong' : undefined}>
                    {l.strong ? <strong>{l.text}</strong> : l.text}
                    {l.optional && <span className="muted"> (optional)</span>}
                  </li>
                ))}
              </ul>
            )}
            {plugin.builds && <p className="muted">It is built on your phone from its source, with a command you see in the review.</p>}
            <p className="muted">This is a summary. The app's review lists every permission and warning before you install.</p>
          </section>

          <section className="plugin-box">
            <h2>Source</h2>
            <ul className="plugin-links">
              <li>
                <a href={repo} target="_blank" rel="noopener noreferrer">{plugin.repo} on GitHub</a>
              </li>
              <li>
                <a href={`${repo}/releases`} target="_blank" rel="noopener noreferrer">Releases</a>
              </li>
              <li>
                <a href={`${repo}/issues`} target="_blank" rel="noopener noreferrer">Report a problem</a>
              </li>
            </ul>
          </section>
        </aside>
      </div>
    </section>
  )
}

function Detail({ registry, id }) {
  const known = registry.byId.has(id) ? id : null
  const versions = useVersions(known)
  const details = useDetails(known)
  return <PluginPage key={id} registry={registry} id={id} versions={versions} details={details} />
}

function Unavailable({ state }) {
  useTitle('Plugins - WhatCode')
  return (
    <section className="forum-missing">
      <h1>Plugins</h1>
      <p className="state">{UNAVAILABLE[state.reason] ?? 'The plugin list is not available in this copy of the site.'}</p>
      <p>
        You can still search the plugins inside the app (Settings, Tools, Plugins) or ask on{' '}
        <a href={DISCORD_URL} target="_blank" rel="noopener noreferrer">Discord</a>.
      </p>
      {state.generatedAt && <p className="muted">Checked <time dateTime={state.generatedAt}>{when(state.generatedAt)}</time>.</p>}
    </section>
  )
}

function Problem({ state, onRetry }) {
  useTitle('Plugins - WhatCode')
  return (
    <section className="forum-missing">
      <h1>Plugins</h1>
      <p className="state" role="alert">
        {state.reason === 'missing' ? 'The plugin list was not found in this copy of the site.' : 'The plugin list could not be loaded.'}
      </p>
      <p>
        <button type="button" className="textbtn" onClick={onRetry}>Try again</button>
      </p>
    </section>
  )
}

export function PluginsView({ state, route, onRetry }) {
  if (state.status === 'loading') {
    return (
      <section className="forum-missing">
        <h1>Plugins</h1>
        <p className="state" role="status">Loading…</p>
      </section>
    )
  }
  if (state.status === 'unavailable') return <Unavailable state={state} />
  if (state.status === 'error') return <Problem state={state} onRetry={onRetry} />
  if (route.slug) return <Detail registry={state.registry} id={route.slug} />
  return <PluginList registry={state.registry} />
}

export default function Plugins({ route }) {
  const state = usePlugins()
  return <PluginsView state={state} route={route} onRetry={state.retry} />
}

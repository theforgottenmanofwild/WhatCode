import { to } from '../base.js'
import { useDeferredValue, useEffect, useMemo, useState } from 'react'
import { DISCORD_URL, PLUGIN_REGISTRY_REPO_URL } from '../config.js'
import { entrySummary, installLink, permissionLines, pluginPath, queryWords, repoUrl, searchPlugins, versionMarks } from '../plugins.js'
import { usePlugins, useVersions } from '../usePlugins.js'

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

function Card({ plugin, words }) {
  return (
    <li className="plugin-card">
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
      <p className="muted plugin-asks">{entrySummary(plugin)}</p>
      {plugin.tags.length > 0 && (
        <p className="plugin-tags">
          {plugin.tags.map((t) => (
            <span className="chip" key={t}>{t}</span>
          ))}
        </p>
      )}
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
  return <VersionList versions={state.data} newest={plugin.tag} />
}

export function PluginPage({ registry, id, versions }) {
  const plugin = registry.byId.get(id)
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
  return (
    <section className="forums plugin-page">
      <p>
        <a href={to('/plugins')}>‹ All plugins</a>
      </p>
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

      <h2>Versions</h2>
      <Versions plugin={plugin} state={versions} />
      <p className="muted">Opening a link here always takes the newest version. In the app you can choose an older one.</p>

      <h2>Source</h2>
      <p>
        <a href={repoUrl(plugin.repo)} target="_blank" rel="noopener noreferrer">{plugin.repo} on GitHub</a>
      </p>
    </section>
  )
}

function Detail({ registry, id }) {
  const versions = useVersions(registry.byId.has(id) ? id : null)
  return <PluginPage registry={registry} id={id} versions={versions} />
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

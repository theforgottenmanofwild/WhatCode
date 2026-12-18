import { useMemo } from 'react'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { slugify } from './SourceMarkdown.jsx'

// A readme or changelog from a plugin's repository, shown in the page's own style. It comes from outside, so:
// HTML in it is not shown (it is dropped, never run), images are not loaded (their description is shown instead),
// and only web and mail links are kept. A link to a file of the repository goes to that file on GitHub.

const LEVEL = { h1: 'h3', h2: 'h4', h3: 'h5', h4: 'h6', h5: 'h6', h6: 'h6' }

const plain = (c) =>
  typeof c === 'string' ? c : Array.isArray(c) ? c.map(plain).join('') : c?.props?.children != null ? plain(c.props.children) : ''

/** Where a link in the text leads: { kind: 'anchor' | 'external' | 'none', href }. */
export function resolveLink(href, repo, ref) {
  const link = String(href ?? '').trim()
  if (link.startsWith('#')) return { kind: 'anchor', href: link }
  if (/^(https?:|mailto:)/i.test(link)) return { kind: 'external', href: link }
  if (!link || link.startsWith('//') || /^[a-z][a-z0-9+.-]*:/i.test(link)) return { kind: 'none', href: '' }
  const path = link
    .split(/[?#]/)[0]
    .split('/')
    .filter((part) => part && part !== '.' && part !== '..')
    .map(encodeURIComponent)
    .join('/')
  return { kind: 'external', href: `https://github.com/${repo}/blob/${ref ? encodeURIComponent(ref) : 'HEAD'}/${path}` }
}

function makeComponents(repo, ref, prefix) {
  const heading = (name) =>
    function Heading({ node, children, ...rest }) {
      const Tag = LEVEL[name]
      const id = slugify(plain(children))
      return (
        <Tag {...rest} id={id ? prefix + id : undefined}>
          {children}
        </Tag>
      )
    }
  return {
    h1: heading('h1'),
    h2: heading('h2'),
    h3: heading('h3'),
    h4: heading('h4'),
    h5: heading('h5'),
    h6: heading('h6'),
    a({ node, href, children }) {
      const r = resolveLink(href, repo, ref)
      if (r.kind === 'anchor') {
        return (
          <a
            href={r.href}
            onClick={(e) => {
              e.preventDefault()
              let id = r.href.slice(1)
              try {
                id = decodeURIComponent(id)
              } catch {
                // keep as written
              }
              document.getElementById(prefix + id)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
            }}
          >
            {children}
          </a>
        )
      }
      if (r.kind === 'external') {
        return (
          <a href={r.href} target="_blank" rel="noopener noreferrer nofollow ugc">
            {children}
          </a>
        )
      }
      return <span>{children}</span>
    },
    img({ node, alt }) {
      return alt ? <em className="md-image-alt">{alt}</em> : null
    },
    table({ node, children }) {
      return (
        <div className="table-wrap" tabIndex={0} role="region" aria-label="Table, scrolls sideways">
          <table>{children}</table>
        </div>
      )
    },
  }
}

/** `repo` is the "owner/name" it comes from and `tag` the version it was read at; `prefix` keeps heading addresses apart. */
export default function PluginMarkdown({ repo, tag = null, prefix = 'md-', children }) {
  const components = useMemo(() => makeComponents(repo, tag, prefix), [repo, tag, prefix])
  const source = String(children ?? '').replace(/\r\n?/g, '\n')
  return (
    <div className="fmd src-md plugin-md">
      <ReactMarkdown remarkPlugins={[remarkGfm]} components={components}>
        {source}
      </ReactMarkdown>
    </div>
  )
}

/** Whether the text has pictures or HTML that this page does not show, so it can say so. */
export const hasHidden = (source) => /!\[[^\]]*\]\(|<img\b|<picture\b|<svg\b|<video\b/i.test(String(source ?? ''))

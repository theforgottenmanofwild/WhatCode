// Writes public/plugin-data/, the snapshot the Plugins pages and their link previews are made from.
//   npm run plugins
//
// Reads the public plugin registry over https, and each plugin's readme, changelog and contributors from GitHub. No token
// is needed; one only raises GitHub's request limit. When the registry cannot be read (GitHub is down, the
// registry has moved, its files are in a format this site does not know yet), it writes an "unavailable" snapshot and
// succeeds: the site is built without the plugin pages, and the build is never failed for it.
import { mkdir, rm, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { buildSnapshot, DEFAULT_REGISTRY, githubFetch, unavailable } from './plugins.mjs'

const OUT = fileURLToPath(new URL('../public/plugin-data/', import.meta.url))

async function put(name, text) {
  const file = join(OUT, name)
  await mkdir(dirname(file), { recursive: true })
  await writeFile(file, text)
}

await rm(OUT, { recursive: true, force: true })

try {
  // The token (there is one in the site workflow) only raises GitHub's request limit, and goes to api.github.com alone.
  const repoFetch = githubFetch(process.env.GITHUB_TOKEN || process.env.GH_TOKEN || '')
  const files = await buildSnapshot({ base: process.env.PLUGIN_REGISTRY_URL || DEFAULT_REGISTRY, repoFetch })
  for (const [name, text] of files) await put(name, text)
  const count = JSON.parse(files.get('index.json')).plugins.length
  const versions = [...files.keys()].filter((k) => k.startsWith('versions/')).length
  const details = [...files.keys()].filter((k) => k.startsWith('details/')).length
  console.log(`plugins: ${count} plugins, ${versions} version files, ${details} readme files`)
} catch (err) {
  await put('index.json', unavailable('registry-unreachable'))
  console.warn(`plugins: the registry could not be used (${err.message}); built without plugin pages.`)
}

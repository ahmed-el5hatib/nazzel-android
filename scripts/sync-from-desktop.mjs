#!/usr/bin/env node
/**
 * Pull the brand out of the desktop repo.
 *
 * The desktop app is the source of truth for the identity: the icon, the mark,
 * the typefaces and the colour tokens. Nothing here is maintained twice. Run
 * this after a change on desktop and the Android build picks it up:
 *
 *   node scripts/sync-from-desktop.mjs                 # clone/pull, then copy
 *   node scripts/sync-from-desktop.mjs --desktop PATH  # use a local checkout
 *   node scripts/sync-from-desktop.mjs --check         # exit 1 if anything drifted
 *
 * Strings are different: the desktop window writes each sentence where it is
 * used, as t('عربي', 'English'), with no keys to join on. So the script pulls
 * every pair out into `brand/strings-from-desktop.json` and tells you which ones
 * are new or changed since the last sync, and the Android strings.xml is updated
 * by hand where the wording matters. It cannot rename a string for you.
 */
import { execFileSync } from 'node:child_process'
import { cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const RES = join(ROOT, 'app/src/main/res')
const BRAND = join(ROOT, 'brand')
const DESKTOP_REPO = 'https://github.com/ahmed-el5hatib/nazzel.git'
const CACHE = join(ROOT, '.desktop-cache')

const args = process.argv.slice(2)
const check = args.includes('--check')
const desktopFlag = args.indexOf('--desktop')
const desktop = desktopFlag >= 0 ? resolve(args[desktopFlag + 1]) : null

/** The desktop checkout: the one you named, or a shallow clone kept beside this project. */
function desktopRoot() {
  if (desktop) {
    if (!existsSync(join(desktop, 'src/renderer/src/styles.css'))) {
      throw new Error(`not a Nazzel desktop checkout: ${desktop}`)
    }
    return desktop
  }
  if (existsSync(join(CACHE, '.git'))) {
    execFileSync('git', ['-C', CACHE, 'pull', '--ff-only', '--depth', '1'], { stdio: 'inherit' })
  } else {
    rmSync(CACHE, { recursive: true, force: true })
    execFileSync('git', ['clone', '--depth', '1', DESKTOP_REPO, CACHE], { stdio: 'inherit' })
  }
  return CACHE
}

/** The tokens both themes share, and the ones that differ. */
const TOKENS = [
  ['bg', '--bg'],
  ['bg_soft', '--bg-soft'],
  ['panel', '--panel'],
  ['panel_2', '--panel-2'],
  ['line', '--line'],
  ['line_soft', '--line-soft'],
  ['text', '--text'],
  ['muted', '--muted'],
  ['muted_2', '--muted-2'],
  ['accent', '--accent'],
  ['accent_strong', '--accent-strong'],
  ['green', '--green'],
  ['amber', '--amber'],
  ['red', '--red']
]

function block(css, selector) {
  // The theme selector also appears on component rules ([data-theme='light'] .job-note),
  // so take the block that actually carries the tokens.
  let from = 0
  while (from < css.length) {
    const at = css.indexOf(selector, from)
    if (at < 0) break
    const open = css.indexOf('{', at)
    const close = css.indexOf('}', open)
    const body = css.slice(open + 1, close)
    if (body.includes('--bg:')) return body
    from = at + selector.length
  }
  throw new Error(`styles.css has no ${selector} token block`)
}

function readTokens(css, selector) {
  const body = block(css, selector)
  const found = {}
  for (const [, name, value] of body.matchAll(/(--[a-z0-9-]+)\s*:\s*([^;]+);/g)) {
    found[name] = value.trim()
  }
  return found
}

function colours(tokens, extra) {
  const lines = TOKENS.map(([name, token]) => {
    const value = tokens[token]
    if (!value) throw new Error(`token ${token} is missing`)
    return `    <color name="${name}">${value.toUpperCase()}</color>`
  })
  for (const [name, value] of extra) lines.push(`    <color name="${name}">${value}</color>`)
  return lines.join('\n')
}

function coloursXml(comment, tokens, extra) {
  return `<?xml version="1.0" encoding="utf-8"?>
${comment}
<resources>
${colours(tokens, extra)}
</resources>
`
}

/** Every t('ar', 'en') pair in the window, in the order it is written. */
function strings(root) {
  const dir = join(root, 'src/renderer/src')
  const pairs = new Map()
  const walk = (folder) => {
    for (const entry of readdirSync(folder, { withFileTypes: true })) {
      const path = join(folder, entry.name)
      if (entry.isDirectory()) walk(path)
      else if (/\.tsx?$/.test(entry.name)) {
        const text = readFileSync(path, 'utf8')
        for (const m of text.matchAll(/\bt\(\s*'((?:[^'\\]|\\.)*)'\s*,\s*'((?:[^'\\]|\\.)*)'\s*\)/g)) {
          pairs.set(m[1], m[2])
        }
      }
    }
  }
  walk(dir)
  return pairs
}

function write(path, content) {
  const current = existsSync(path) ? readFileSync(path, 'utf8') : null
  if (current === content) return { path, changed: false }
  if (!check) {
    mkdirSync(dirname(path), { recursive: true })
    writeFileSync(path, content)
  }
  return { path, changed: true }
}

const root = desktopRoot()
const css = readFileSync(join(root, 'src/renderer/src/styles.css'), 'utf8')
const dark = readTokens(css, ':root')
// The light block only overrides some tokens; the rest fall back to :root, the way CSS does.
const light = { ...dark, ...readTokens(css, "[data-theme='light']") }

const results = []
results.push(write(
  join(RES, 'values/colors.xml'),
  coloursXml(
    "<!-- Generated by scripts/sync-from-desktop.mjs from the desktop app's styles.css\n     ([data-theme='light']). Do not edit here; edit the desktop theme and re-run. -->",
    light,
    [['on_accent', '#FFFFFF'], ['brand_green', '#12B184']]
  )
))
results.push(write(
  join(RES, 'values-night/colors.xml'),
  coloursXml(
    "<!-- Generated by scripts/sync-from-desktop.mjs from the desktop app's styles.css (:root).\n     Do not edit here; edit the desktop theme and re-run. -->",
    dark,
    [['on_accent', '#04211D'], ['brand_green', '#12B184']]
  )
))

const brandSource = join(root, 'assets/brand')
const fontsSource = join(root, 'src/renderer/public/fonts')
const files = [
  [join(brandSource, 'nazzel-icon-512.png'), 'mipmap-xxxhdpi/ic_launcher.png'],
  [join(brandSource, 'nazzel-mark-green.png'), 'drawable-nodpi/logo_mark.png'],
  [join(brandSource, 'nazzel-mark-white.png'), 'drawable-nodpi/mark_white.png'],
  // The mouse, kept as the vector it is on desktop. Android cannot read an SVG, so the
  // drawable beside it (ic_nazzel_mouse.xml) is its VectorDrawable form; this copy is what
  // tells you the artwork changed and the drawable needs regenerating.
  // kept under brand/, never in res/: Android cannot package an .svg resource, so this
  // copy is only the record that the artwork changed and ic_nazzel_mouse.xml needs redrawing.
  [join(brandSource, 'nazzel-icon.svg'), '../brand/nazzel-icon.svg'],
  [join(fontsSource, 'Cairo.ttf'), 'font/cairo.ttf'],
  [join(fontsSource, 'NotoSansArabic.ttf'), 'font/noto_sans_arabic.ttf'],
  [join(fontsSource, 'ArefRuqaa-Regular.ttf'), 'font/aref_ruqaa.ttf']
]
for (const [from, to] of files) {
  if (!existsSync(from)) throw new Error(`missing in the desktop repo: ${from}`)
  const target = to.startsWith('../') ? join(ROOT, to.slice(3)) : join(RES, to)
  const same = existsSync(target) && readFileSync(target).equals(readFileSync(from))
  if (!same && !check) {
    mkdirSync(dirname(target), { recursive: true })
    cpSync(from, target)
  }
  results.push({ path: target, changed: !same })
}

// The strings the window says, so a change on desktop is visible here.
const pairs = strings(root)
const catalogue = {}
for (const [ar, en] of [...pairs.entries()].sort(([a], [b]) => a.localeCompare(b))) catalogue[ar] = en
const cataloguePath = join(BRAND, 'strings-from-desktop.json')
const previous = existsSync(cataloguePath) ? JSON.parse(readFileSync(cataloguePath, 'utf8')) : {}
const added = Object.keys(catalogue).filter((key) => !(key in previous))
const removed = Object.keys(previous).filter((key) => !(key in catalogue))
const changed = Object.keys(catalogue).filter((key) => key in previous && previous[key] !== catalogue[key])
results.push(write(cataloguePath, JSON.stringify(catalogue, null, 2) + '\n'))

const drifted = results.filter((r) => r.changed)
if (drifted.length) {
  console.log(check ? 'drifted from desktop:' : 'updated from desktop:')
  for (const item of drifted) console.log('  ' + item.path.replace(ROOT + '/', ''))
} else {
  console.log('already in sync with desktop.')
}
if (added.length || removed.length || changed.length) {
  console.log(`strings: ${added.length} new, ${changed.length} reworded, ${removed.length} gone`)
  for (const key of added) console.log(`  + ${key}  →  ${catalogue[key]}`)
  for (const key of changed) console.log(`  ~ ${key}  →  ${catalogue[key]}`)
  for (const key of removed) console.log(`  - ${key}`)
}
if (check && drifted.length) process.exit(1)

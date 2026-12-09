# Emmet abbreviations

Type a short abbreviation, press **Tab**, and the editor writes the tags or the CSS it stands for. `ul>li*3` becomes a list with three items, and `pos:a` becomes `position: absolute;`. It works in HTML, XML, SVG, JSX, TSX, CSS, SCSS and Less files, and everything happens on the phone: nothing is sent anywhere.

## Turning it on and off

**Settings > Tools > Code editor > Snippets > Abbreviations** switches it on or off (independently of **Expand with Tab** for snippets). With **Abbreviations** off, **Tab** only indents and the small hint described below is not shown.

## The hint above the cursor

While the word before the cursor is an abbreviation, a small box above the cursor shows what **Tab** would write. It never takes a tap, and it goes when you move on, scroll or leave the editor. A long result shows its first eight lines and ends with "…". In HTML and XML the hint only appears at the start of a line or right after a tag, so a word of a sentence that is also a tag name, such as "form" or "link", does not bring it up. **Tab** still expands such a word if you press it there.

## Where the cursor ends up

By default the cursor is at the end of the new text, so you carry on typing from there and there are no places to tab through. You can change that for HTML, XML and JSX in **Settings > Tools > Code editor > Snippets**, under **Abbreviations**, where the cursor goes after **Tab** expands:

- **At the end of what it writes** (the default).
- **In the first empty place, Tab goes to the next** — Every empty attribute and empty element is a place to fill in, in the order they are written. `a` gives `<a href=""></a>` with the cursor in the `href`; **Tab** goes into the element, and one more **Tab** to the end. **Shift+Tab** goes back, and **ESC** stops, as with snippets.

In CSS the choice makes no difference: a property written with no value, such as `bgc`, always leaves the cursor where the value goes, before the `;`.

## Markup: HTML, XML, SVG and JSX

| Write | You get |
| --- | --- |
| `div#main.box.wide` | a div with an id and two classes |
| `a[href=x target=_blank]` | attributes; values with spaces go in quotes: `[title="two words"]` |
| `p{Hello}` | text inside; `{text}` alone is text with no tag |
| `ul>li` | `li` inside `ul` |
| `h1+p` | `p` after `h1` |
| `div>p>span^footer` | `^` climbs one level up (`^^` two) |
| `li*3` | three items |
| `li.item$*3` | `$` is the number of the copy: `item1`, `item2`, `item3`; `$$` gives 01, 02; `$@-` counts down; `$@3` starts at 3 |
| `(dt+dd)*2` | a group, repeated |
| `ul+` | a list with an item inside; the same for `table+`, `select+`, `tr+`, `dl+` |
| `.box`, `ul>.item` | no tag name: a div, or the child that suits the parent (li in a list, td in a row, option in a select, span in a paragraph) |
| `lorem`, `p>lorem10` | filler text; `lorem10` is ten words. The same abbreviation always gives the same text |
| `!` or `html:5` | a whole HTML page (HTML files only); `!!!` is only the doctype |

Short names write the attributes a tag needs: `a:link`, `a:mail`, `link:css`, `meta:vp`, `btn:s`, `input:c`, `form:post` and more, and `bq` is a blockquote. Some tags get their usual attributes by themselves, such as `href` on a link and `src` and `alt` on an image. An inline tag that is the only thing in its parent stays on its line: `li>a` is `<li><a href=""></a></li>`.

Which names are taken depends on the file:

- **HTML** takes only the tag names HTML has, and names with a hyphen, so **Tab** after a plain word still indents. Empty tags are written `<br>`.
- **XML and SVG** take every name and add no attributes of their own. `item/` writes `<item/>`.
- **JSX and TSX** (files ending in `.jsx` or `.tsx`) write `className` and `htmlFor`, close empty tags as `<img />`, take component names that start with a capital letter (`Card/` is `<Card />`), and keep `onClick={handler}` with its braces. In these files an abbreviation only expands where a tag can start: at the start of a line, or after `(`, `>`, `=`, `?`, `:`, `&`, `|` or `return`. So `i` in `for (let i = 0; i` stays a variable. Other `.js` and `.ts` files do not expand abbreviations.

## CSS, SCSS and Less

**Tab** at the start of a declaration inside `{ }` expands:

| Write | You get |
| --- | --- |
| `m10`, `p10-20`, `m-10-auto` | `margin: 10px;`, `padding: 10px 20px;`, `margin: -10px auto;` |
| `w50p`, `fz1.5r`, `h100v` | `width: 50%;`, `font-size: 1.5rem;`, `height: 100vh;` (`p` %, `e` em, `r` rem, `x` ex, `v` vh, `w` vw) |
| `fw700`, `lh1.4`, `zi10` | numbers with no unit |
| `c#f`, `bgc#e0` | `color: #ffffff;`, `background-color: #e0e0e0;` |
| `df`, `jcsb`, `tac` | whole declarations such as `display: flex;` |
| `pos:a`, `ov:h`, `d:f` | a property and a keyword: `position: absolute;`, `overflow: hidden;`, `display: flex;` |
| `jc:sb`, `ai:fe`, `d:ib` | the keyword by the first letters of its words: `space-between`, `flex-end`, `inline-block` |
| `m:a` | `margin: auto;` (`auto`, `none`, `inherit`, `initial` and `unset` work for any property) |
| `pad`, `wid`, `mar`, `color` | a property written in part: the shortest one that starts so, with a place for its value |

A word that is no abbreviation, such as `main` or `div` in a nested rule, is left alone and **Tab** indents.

## Not covered

Wrapping the selected text in an abbreviation, and Emmet's filters and actions beyond expanding, are not part of the editor yet.

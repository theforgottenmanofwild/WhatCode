// The terminal screen as the app draws it: a tab bar with a + button, the shell's output in the editor's colors
// and the row of extra keys under it. The folder and the commands are a made-up sample that matches the explorer.

const PROMPT = '~/Projects'

// The keys of the extra-keys row, which scrolls sideways in the app.
const KEYS = ['Esc', 'Tab', 'Ctrl', 'Alt', '\u2190', '\u2193', '\u2191', '\u2192']

function Prompt() {
  return (
    <>
      <span className="tm-path">{PROMPT}</span>
      <span> $ </span>
    </>
  )
}

export default function TerminalMock() {
  return (
    <>
      <div className="ed-bar">
        <span className="ed-burger">{'\u2630'}</span>
        <span className="ed-title">Terminal</span>
        <span className="ed-menu">{'\u22EE'}</span>
      </div>
      <div className="tm-tabs">
        <span className="tm-tab">
          {'bash'}
          <span className="tm-close">{'\u00D7'}</span>
        </span>
        <span className="tm-plus">+</span>
      </div>
      <pre className="tm-screen">
        <Prompt />
        {'ls\n'}
        {'assets      index.html  main.js\n'}
        {'README.md   src         style.css\n'}
        <Prompt />
        {'git status\n'}
        {'On branch main\n'}
        {'nothing to commit, working tree clean\n'}
        <Prompt />
        <span className="ed-caret" />
      </pre>
      <div className="ed-keys tm-keys">
        <div className="ed-symbols">
          {KEYS.map((k) => (
            <span className="ed-key" key={k}>{k}</span>
          ))}
        </div>
      </div>
    </>
  )
}

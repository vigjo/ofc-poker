import { useState } from 'react'
import type { FormEvent } from 'react'
import { createRoot } from 'react-dom/client'
import { analyzeOnDevice, analyzeOnVps, supportsOnDevice } from './solver-client'
import type { Analysis, Board, Engine, Errors, Move, Row } from './solver-client'
import './study.css'

const ROWS = ['top', 'middle', 'bottom'] as const
const CAPACITY = { top: 3, middle: 5, bottom: 5 }
type BoardFields = Record<Row, string>
type Section = 'hero' | 'opponent'
type SpotFields = Record<Section, BoardFields> & { draw: string; discards: string }
const ENGINE_KEY = 'ofc.study.engine'

const EXAMPLE: SpotFields = {
  hero: { top: 'Qh Qd', middle: '8c 8d 8s 4h', bottom: '9s Ts Js Qs Ks' },
  opponent: { top: 'Jd Jc 3s', middle: '7c 7d 7s Kc 4c', bottom: '2h 5h 6h 9h Th' },
  draw: 'Ah 2c 8h',
  discards: '',
}
const SUITS: Record<string, string> = { c: '♣', d: '♦', h: '♥', s: '♠' }
const NUMBER = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const POINTS = new Intl.NumberFormat('en-US', {
  minimumFractionDigits: 2, maximumFractionDigits: 2, signDisplay: 'exceptZero',
})

function splitCards(value: string) {
  return value.trim().split(/[\s,]+/).filter(Boolean)
}

function readBoard(fields: BoardFields): Board {
  return { top: splitCards(fields.top), middle: splitCards(fields.middle), bottom: splitCards(fields.bottom) }
}

function Card({ code, added = false }: { code: string; added?: boolean }) {
  const suit = code[1].toLowerCase()
  return (
    <span className={`card ${suit === 'd' || suit === 'h' ? 'red' : ''} ${added ? 'added' : ''}`} aria-label={code}>
      <span>{code[0].toUpperCase() === 'T' ? '10' : code[0].toUpperCase()}</span>
      <span aria-hidden="true">{SUITS[suit]}</span>
    </span>
  )
}

function Field({ name, label, value, hint, error, onChange }: {
  name: string; label: string; value: string; hint?: string; error?: string; onChange: (value: string) => void
}) {
  return (
    <div className="field">
      <label htmlFor={name}>{label}{hint && <span>{hint}</span>}</label>
      <input id={name} name={name} value={value} onChange={event => onChange(event.target.value)}
        aria-invalid={Boolean(error)} aria-describedby={error ? `${name}-error` : undefined}
        autoComplete="off" autoCapitalize="off" spellCheck={false} />
      {error && <p className="error" id={`${name}-error`}>{error}</p>}
    </div>
  )
}

function BoardInput({ section, fields, errors, onChange }: {
  section: Section; fields: BoardFields; errors: Errors; onChange: (row: Row, value: string) => void
}) {
  const placed = ROWS.reduce((count, row) => count + splitCards(fields[row]).length, 0)
  return (
    <fieldset className="board-input">
      <legend>{section === 'hero' ? 'Your board' : 'Opponent board'}</legend>
      <p className="muted board-count">{placed} placed · {section === 'hero' ? '11 required' : '11 or 13 required'}</p>
      {errors[section] && <p className="error">{errors[section]}</p>}
      {ROWS.map(row => (
        <Field key={row} name={`${section}.${row}`} label={row} hint={`max ${CAPACITY[row]}`}
          value={fields[row]} error={errors[`${section}.${row}`]} onChange={value => onChange(row, value)} />
      ))}
    </fieldset>
  )
}

function Preview({ hero, move }: { hero: Board; move: Move }) {
  return (
    <article className="preview" aria-label="Completed hero board">
      <h3>Move preview</h3>
      {ROWS.map(row => (
        <div className="preview-row" key={row}>
          <span className="row-name">{row}</span>
          <div className="card-line">
            {hero[row].map(code => <Card code={code} key={code} />)}
            {move.move.placements.filter(placement => placement.row.toLowerCase() === row)
              .map(({ card }) => <Card code={card} added key={card} />)}
          </div>
        </div>
      ))}
      <div className="preview-discard">
        <span className="row-name">Discard</span>
        <Card code={move.move.discard} />
      </div>
    </article>
  )
}

function Results({ analysis, hero, selected, select }: {
  analysis: Analysis; hero: Board; selected: number; select: (index: number) => void
}) {
  const first = analysis.actionOrder === 'first'
  return (
    <>
      <p className="model">
        <strong>{first ? 'You act first' : 'You act second'}</strong>
        <span>{first
          ? `Exact under the uniform-draw, best-score-response model · ${analysis.outcomes.toLocaleString('en-US')} draws`
          : 'Exact score against the completed opponent board'}</span>
      </p>
      <div className="move-list" role="group" aria-label="Ranked moves">
        {analysis.moves.map((move, index) => (
          <button key={index} className="move" type="button" aria-pressed={selected === index}
            onClick={() => select(index)}>
            <span className="move-placements">
              {move.move.placements.map(({ card, row }) => (
                <span key={card}><Card code={card} /> <span className="row-name">{row.toLowerCase()}</span></span>
              ))}
              <span className="discard"><Card code={move.move.discard} /> <span className="row-name">discard</span></span>
            </span>
            <span className="move-status">
              <span className={move.fouled ? 'fouled' : undefined}>{move.fouled ? 'Foul' : 'Clean'}</span>
              <span>Fantasyland {move.fantasyland ? 'yes' : 'no'}</span>
            </span>
            <span className="move-value">
              <strong>{POINTS.format(move.ev)} <small>pts</small></strong>
              <span>{move.evGap === 0 ? 'Best EV' : `${move.evGap < 0.01 ? '<0.01' : NUMBER.format(move.evGap)} behind`}</span>
            </span>
          </button>
        ))}
      </div>
      <Preview hero={hero} move={analysis.moves[selected]} />
    </>
  )
}

function App() {
  const [deviceSupported] = useState(supportsOnDevice)
  const [engine, setEngine] = useState<Engine | null>(() => {
    try {
      if (localStorage.getItem(ENGINE_KEY) === 'vps') return 'vps'
    } catch { /* Storage can be unavailable in private browsing. */ }
    return deviceSupported ? 'device' : null
  })
  const [deviceError, setDeviceError] = useState(false)
  const [fields, setFields] = useState(EXAMPLE)
  const [result, setResult] = useState<{ analysis: Analysis; hero: Board } | null>(null)
  const [errors, setErrors] = useState<Errors>({})
  const [pending, setPending] = useState(false)
  const [selected, setSelected] = useState(0)

  function edit(next: SpotFields) {
    setFields(next)
    setResult(null)
    setErrors({})
  }

  function chooseEngine(next: Engine) {
    setEngine(next)
    setResult(null)
    setErrors({})
    setDeviceError(false)
    try { localStorage.setItem(ENGINE_KEY, next) }
    catch { /* The selection still applies to this page. */ }
  }

  async function analyze(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!engine) return
    const hero = readBoard(fields.hero)
    setPending(true)
    setErrors({})
    setResult(null)
    try {
      setDeviceError(false)
      const spot = {
        hero, opponent: readBoard(fields.opponent), draw: splitCards(fields.draw), discards: splitCards(fields.discards),
      }
      const outcome = await (engine === 'device' ? analyzeOnDevice(spot) : analyzeOnVps(spot))
      if ('errors' in outcome) {
        setErrors(outcome.errors)
        return
      }
      setSelected(0)
      setResult({ analysis: outcome, hero })
    } catch {
      if (engine === 'device') setDeviceError(true)
      else setErrors({ spot: 'The VPS could not analyze this spot. Try again or use On-device.' })
    } finally {
      setPending(false)
    }
  }

  return (
    <main className="shell">
      <header className="masthead">
        <div className="wordmark"><span aria-hidden="true">♠</span> OFC Study</div>
        {import.meta.env.BASE_URL === '/ofc/solver/' && <a href="/ofc/">Back to OFC</a>}
        <p>Heads-up Pineapple<span aria-hidden="true"> / </span>1–6 scoring</p>
      </header>
      <div className="intro">
        <h1>Final street</h1>
        <p>Compare every placement for your last three cards.</p>
      </div>
      <div className="workspace">
        <section className="editor" aria-labelledby="editor-title">
          <div className="section-heading">
            <div><h2 id="editor-title">Set up the spot</h2><p>Enter card codes like Ah, Tc, and 8s.</p></div>
          </div>
          <form onSubmit={analyze}>
            <fieldset className="editor-fields" disabled={pending}>
              <fieldset className="engine-choice">
                <legend>Run analysis on</legend>
                <label>
                  <input type="radio" name="engine" checked={engine === 'device'} disabled={!deviceSupported}
                    onChange={() => chooseEngine('device')} /> On-device
                </label>
                <label>
                  <input type="radio" name="engine" checked={engine === 'vps'}
                    onChange={() => chooseEngine('vps')} /> VPS
                </label>
                <p>{engine === 'vps' ? 'Analyzing sends this spot to the server.' : 'On-device analysis keeps this spot in your browser.'}</p>
              </fieldset>
              <div className="examples">
                <span>Load example</span>
                <button type="button" onClick={() => edit({
                  ...EXAMPLE, opponent: { ...EXAMPLE.opponent, top: 'Jd Jc', middle: '7c 7d 7s 4c' },
                })}>Act first</button>
                <button type="button" onClick={() => edit(EXAMPLE)}>Act second</button>
              </div>
              <div className="board-stack">
                {(['hero', 'opponent'] as const).map(section => (
                  <BoardInput key={section} section={section} fields={fields[section]} errors={errors}
                    onChange={(row, value) => edit({ ...fields, [section]: { ...fields[section], [row]: value } })} />
                ))}
              </div>
              <div className="draw-fields">
                <Field name="draw" label="Your draw" hint="3 cards" value={fields.draw} error={errors.draw}
                  onChange={draw => edit({ ...fields, draw })} />
                <Field name="discards" label="Earlier discards" hint="optional" value={fields.discards} error={errors.discards}
                  onChange={discards => edit({ ...fields, discards })} />
              </div>
              <button className="analyze" type="submit" disabled={!engine}>{pending ? 'Analyzing…' : 'Analyze spot'} <span aria-hidden="true">→</span></button>
            </fieldset>
          </form>
          {((!deviceSupported && !engine) || deviceError) && (
            <div className="engine-fallback">
              <p role="alert">{deviceSupported ? 'The on-device solver could not run.' : 'This browser cannot run the on-device solver.'}</p>
              <button type="button" onClick={() => chooseEngine('vps')}>Use VPS</button>
            </div>
          )}
          {Object.keys(errors).length > 0 && <p className="error form-error" role="alert">{errors.spot ?? 'Check the highlighted fields.'}</p>}
        </section>
        <section className="results" aria-labelledby="results-title" aria-busy={pending}>
          <div className="section-heading">
            <div><h2 id="results-title">Move comparison</h2><p>Ranked by current-hand points.</p></div>
          </div>
          <p className="visually-hidden" role="status">
            {pending ? 'Analyzing the spot' : result ? `${result.analysis.moves.length} legal moves ranked` : ''}
          </p>
          {result ? <Results analysis={result.analysis} hero={result.hero} selected={selected} select={setSelected} />
            : <div className="empty">
              <div className="empty-cards" aria-hidden="true"><span>♣</span><span>♦</span><span>♠</span></div>
              <p>{pending ? 'Evaluating legal moves…' : 'Analyze a spot to see its legal moves and point values.'}</p>
            </div>}
        </section>
      </div>
      <footer>Fantasyland qualification is shown separately from point value.</footer>
    </main>
  )
}

createRoot(document.getElementById('root')!).render(<App />)

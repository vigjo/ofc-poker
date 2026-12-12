import type { Errors, FantasylandResult, Outcome, SolveMessage } from './solver-client'

type FantasylandOutcome = FantasylandResult | { errors: Errors }
type TeaVMInstance = {
  exports: { analyze: (...fields: string[][]) => Outcome; analyzeFantasyland: (draw: string[]) => FantasylandOutcome }
}
const scope = self as unknown as {
  location: Location
  importScripts: (url: string) => void
  TeaVM: { wasmGC: { load: (url: string) => Promise<TeaVMInstance> } }
  onmessage: (event: MessageEvent<SolveMessage>) => void
  postMessage: (message: { outcome: Outcome | FantasylandOutcome } | { failed: true }) => void
}

let engine: Promise<TeaVMInstance> | undefined

async function loadEngine(assetBase?: string) {
  const assets = new URL(assetBase ?? './wasm/', scope.location.href)
  scope.importScripts(new URL('ofc-study.wasm-runtime.js', assets).href)
  return scope.TeaVM.wasmGC.load(new URL('ofc-study.wasm', assets).href)
}

scope.onmessage = async ({ data }) => {
  try {
    const { exports } = await (engine ??= loadEngine(data.assetBase))
    let outcome: Outcome | FantasylandOutcome
    if ('hero' in data) {
      const { hero, opponent, draw, discards } = data
      outcome = exports.analyze(hero.top, hero.middle, hero.bottom, opponent.top, opponent.middle,
        opponent.bottom, draw, discards)
    } else {
      outcome = exports.analyzeFantasyland(data.draw)
    }
    scope.postMessage({ outcome })
  } catch {
    scope.postMessage({ failed: true })
  }
}

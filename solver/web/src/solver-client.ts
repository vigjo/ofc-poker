export type Row = 'top' | 'middle' | 'bottom'
export type Board = Record<Row, string[]>
export type Spot = { hero: Board; opponent: Board; draw: string[]; discards: string[] }
type Placement = { card: string; row: Uppercase<Row> }
export type Move = {
  move: { placements: Placement[]; discard: string }
  ev: number
  evGap: number
  fouled: boolean
  fantasyland: boolean
}
export type Analysis = {
  actionOrder: 'first' | 'second'
  model: 'completed-opponent-board' | 'uniform-draw-best-score-response'
  outcomes: number
  moves: Move[]
}
export type Errors = Record<string, string>
export type Outcome = Analysis | { errors: Errors }
export type FantasylandResult = { best: (Board & { royalties: number; stays: boolean }) | null; partitions: number }
export type FantasylandSpot = { draw: string[] }
export type SolveMessage = (Spot | FantasylandSpot) & { assetBase?: string }
type SolverOutcome = Outcome | FantasylandResult
export type Engine = 'device' | 'vps'
type WorkerResult = { outcome: SolverOutcome } | { failed: true }

export function supportsOnDevice() {
  // A minimal Wasm module containing an empty GC struct type.
  return typeof Worker !== 'undefined' && typeof WebAssembly !== 'undefined'
    && WebAssembly.validate(new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 3, 1, 95, 0]))
}

let worker: Worker | undefined

function runWorker<T extends SolverOutcome>(spot: SolveMessage, signal?: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason)
      return
    }
    const instance = worker ??= new Worker(new URL('./study-worker.ts', import.meta.url))
    const timeout = window.setTimeout(fail, 15_000)

    function cleanup() {
      window.clearTimeout(timeout)
      instance.removeEventListener('message', receive)
      instance.removeEventListener('error', fail)
      signal?.removeEventListener('abort', fail)
    }

    function fail() {
      cleanup()
      instance.terminate()
      worker = undefined
      reject(new Error('On-device solver unavailable'))
    }

    function receive(event: MessageEvent<WorkerResult>) {
      if ('failed' in event.data) {
        fail()
        return
      }
      cleanup()
      resolve(event.data.outcome as T)
    }

    instance.addEventListener('message', receive)
    instance.addEventListener('error', fail)
    signal?.addEventListener('abort', fail, { once: true })
    instance.postMessage(spot)
  })
}

export function analyzeOnDevice(spot: Spot, assetBase?: string, signal?: AbortSignal) {
  return runWorker<Outcome>({ ...spot, assetBase }, signal)
}

export function analyzeFantasylandOnDevice(spot: FantasylandSpot, assetBase?: string, signal?: AbortSignal) {
  return runWorker<FantasylandResult | { errors: Errors }>({ ...spot, assetBase }, signal)
}

async function runVps<T extends SolverOutcome>(
  endpoint: string, spot: Spot | FantasylandSpot, base: string, signal?: AbortSignal,
): Promise<T | { errors: Errors }> {
  if (signal?.aborted) throw signal.reason
  const controller = new AbortController()
  const abort = () => controller.abort()
  const timeout = window.setTimeout(abort, 10_000)
  signal?.addEventListener('abort', abort, { once: true })
  try {
    const response = await fetch(`${base}api/v1/${endpoint}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(spot),
      signal: controller.signal,
    })
    if (response.status === 429) return { errors: { spot: 'VPS busy. Try again or use On-device.' } }
    if (!response.ok && response.status !== 400) throw new Error('VPS analysis failed')
    return await response.json()
  } finally {
    window.clearTimeout(timeout)
    signal?.removeEventListener('abort', abort)
  }
}

export function analyzeOnVps(spot: Spot, base = import.meta.env.BASE_URL, signal?: AbortSignal) {
  return runVps<Outcome>('analyze', spot, base, signal)
}

export function analyzeFantasylandOnVps(spot: FantasylandSpot, base: string, signal?: AbortSignal) {
  return runVps<FantasylandResult>('fantasyland', spot, base, signal)
}

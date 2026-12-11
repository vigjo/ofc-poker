import { expect, test } from '@playwright/test'
import type { Spot } from '../src/solver-client'

const FINAL_STREET: Spot = {
  hero: { top: ['Qh', 'Qd'], middle: ['8c', '8d', '8s', '4h'], bottom: ['9s', 'Ts', 'Js', 'Qs', 'Ks'] },
  opponent: { top: ['Jd', 'Jc'], middle: ['7c', '7d', '7s', '4c'], bottom: ['2h', '5h', '6h', '9h', 'Th'] },
  draw: ['Ah', '2c', '8h'],
  discards: [],
}
const API = '/api/v1/analyze'

test('compares both example spots and previews the selected move', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('radio', { name: 'On-device' })).toBeChecked()
  await page.getByRole('button', { name: 'Act second' }).click()
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  await expect(page.getByText('You act second')).toBeVisible()
  const moves = page.getByRole('group', { name: 'Ranked moves' }).getByRole('button')
  await expect(moves).toHaveCount(6)
  await expect(moves.first()).toContainText('+36.00')
  await expect(moves.first()).toHaveAttribute('aria-pressed', 'true')
  await moves.last().click()
  await expect(moves.last()).toHaveAttribute('aria-pressed', 'true')
  const preview = page.getByRole('article', { name: 'Completed hero board' })
  await expect(preview.locator('.preview-row .added')).toHaveCount(2)
  await expect(preview.locator('.preview-discard .card')).toHaveCount(1)

  await page.getByRole('button', { name: 'Act first' }).click()
  await expect(moves).toHaveCount(0)
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  await expect(page.getByText('You act first')).toBeVisible()
  await expect(page.getByText(/2,925 draws/)).toBeVisible()
  await expect(moves).toHaveCount(6)
})

test('shows an actionable field error and can solve after a correction on mobile', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  const draw = page.getByLabel('Your draw')
  await draw.fill('xx 2c 8h')
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  await expect(draw).toHaveAttribute('aria-invalid', 'true')
  await expect(page.getByText('Invalid card xx. Use a code such as Ah or Tc.')).toBeVisible()
  await draw.fill('Ah 2c 8h')
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  await expect(page.getByRole('article', { name: 'Completed hero board' })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(390)
})

test('rejects invalid JSON, incorrect content types, and non-POST API calls', async ({ request }) => {
  const malformed = await request.post(API, { headers: { 'Content-Type': 'application/json' }, data: '{' })
  expect(malformed.status()).toBe(400)
  expect(await malformed.json()).toHaveProperty('errors.spot')
  expect((await request.post(API, { data: 'hello' })).status()).toBe(415)
  expect((await request.get(API)).status()).toBe(405)
  expect((await request.post(API, { data: { draw: ['x'.repeat(8192)] } })).status()).toBe(413)
})

test('returns the same complete analysis in Wasm and Java', async ({ page, request }) => {
  const uploads: string[] = []
  page.on('request', req => {
    if (new URL(req.url()).pathname === API) uploads.push(req.url())
  })
  await page.goto('/')
  const created = page.waitForEvent('worker')
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  const worker = await created
  await expect(page.getByText('You act second')).toBeVisible()
  const second: Spot = {
    ...FINAL_STREET, opponent: {
      ...FINAL_STREET.opponent, top: ['Jd', 'Jc', '3s'], middle: ['7c', '7d', '7s', 'Kc', '4c'],
    },
  }
  const foul: Spot = {
    hero: { top: ['Ac'], middle: ['8c', '8d', '8s', '4h', '2d'], bottom: ['9s', 'Ts', 'Js', 'Qs', 'Ks'] },
    opponent: { ...second.opponent, top: ['Jh', 'Jc', 'Jd'], bottom: ['2h', '4d', '6h', '9h', 'Th'] },
    draw: ['Ah', 'Ad', '2c'],
    discards: [],
  }
  for (const spot of [FINAL_STREET, { ...FINAL_STREET, discards: ['Ac', '3s', 'Kc'] },
    second, foul, { ...FINAL_STREET, draw: ['xx', '2c', '8h'] }]) {
    const wasm = await page.evaluate(({ url, spot }) => new Promise((resolve, reject) => {
      const instance = new Worker(url)
      instance.onmessage = ({ data }) => {
        instance.terminate()
        if (data.failed) reject(new Error('Could not solve in Wasm'))
        else resolve(data.outcome)
      }
      instance.onerror = reject
      instance.postMessage(spot)
    }), { url: worker.url(), spot })
    const java = await request.post(API, { data: spot })
    expect(wasm).toEqual(await java.json())
  }
  expect(uploads).toHaveLength(0)
})

test('holds the spot when switching engines and remembers the selection', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Earlier discards').fill('Ac')
  await page.getByRole('radio', { name: 'VPS' }).check()
  await expect(page.getByLabel('Earlier discards')).toHaveValue('Ac')
  const upload = page.waitForRequest(req => new URL(req.url()).pathname === API)
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  expect((await upload).postDataJSON().discards).toEqual(['Ac'])
  await expect(page.getByText('You act second')).toBeVisible()
  await page.reload()
  await expect(page.getByRole('radio', { name: 'VPS' })).toBeChecked()
})

test('Fantasyland Wasm and Java agree on the highest-royalty layout', async ({ page, request }) => {
  await page.goto('/')
  const created = page.waitForEvent('worker')
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  const worker = await created
  await page.getByText('You act second').waitFor()
  const draw = ['As', 'Ks', 'Qs', 'Js', 'Ts', '9c', '9d', '9h', '9s', '2c', 'Ac', 'Ad', '3d']
  const data = { draw }
  const wasm = await page.evaluate(({ url, data }) => new Promise((resolve, reject) => {
    const instance = new Worker(url)
    function cleanup() { instance.terminate() }
    instance.onmessage = ({ data }) => {
      cleanup()
      if (data.failed) reject(new Error('Fantasyland solve failed'))
      else resolve(data.outcome)
    }
    instance.onerror = error => { cleanup(); reject(error) }
    instance.postMessage(data)
  }), { url: worker.url(), data })
  const java = await request.post('/api/v1/fantasyland', { data })
  expect(java.status()).toBe(200)
  const result = await java.json()
  expect(wasm).toEqual(result)
  expect(result.partitions).toBe(72_072)
  expect(result.best.royalties).toBeGreaterThan(0)
})

test('requires an explicit VPS choice when Wasm is unavailable and offers a retry when busy', async ({ page }) => {
  await page.addInitScript(() => { WebAssembly.validate = () => false })
  let uploads = 0
  await page.route(`**${API}`, route => {
    uploads++
    return route.fulfill({ status: 429 })
  })
  await page.goto('/')
  await expect(page.getByRole('radio', { name: 'On-device' })).toBeDisabled()
  const analyze = page.getByRole('button', { name: 'Analyze spot' })
  await expect(analyze).toBeDisabled()
  await page.getByRole('button', { name: 'Use VPS' }).click()
  expect(uploads).toBe(0)
  await analyze.click()
  await expect(page.getByText('VPS busy. Try again or use On-device.')).toBeVisible()
  await expect(analyze).toBeEnabled()
})

test('rejects overlapping VPS solves without blocking later requests', async ({ request }) => {
  const burst = await Promise.all(Array.from({ length: 6 }, (_, index) => index % 2 === 0
    ? request.post(API, { data: FINAL_STREET })
    : request.post('/api/v1/fantasyland', {
      data: { draw: ['As', 'Ks', 'Qs', 'Js', 'Ts', '9c', '9d', '9h', '9s', '2c', 'Ac', 'Ad', '3d'] },
    })))
  const statuses = burst.map(response => response.status())
  expect(statuses).toContain(200)
  expect(statuses).toContain(429)
  expect(statuses.every(status => status === 200 || status === 429)).toBeTruthy()
  expect((await request.post(API, { data: FINAL_STREET })).status()).toBe(200)
})

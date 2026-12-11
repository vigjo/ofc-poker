import { expect, test } from '@playwright/test'
import reference from './java-reference.json' with { type: 'json' }

test('compares both example spots and previews the selected move', async ({ page }) => {
  await page.goto('/')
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

test('matches Java reference positions without submitting cards', async ({ page }) => {
  const uploads: string[] = []
  page.on('request', req => {
    if (req.method() === 'POST') uploads.push(req.url())
  })
  await page.addInitScript(() => localStorage.setItem('ofc.study.engine', 'vps'))
  await page.goto('/')
  const created = page.waitForEvent('worker')
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  const worker = await created
  await expect(page.getByText('You act second')).toBeVisible()
  const fixtures = [...reference.finalStreet, reference.fantasyland]
  const results = await page.evaluate(({ url, inputs }) => {
    const instance = new Worker(url)
    return new Promise<unknown[]>((resolve, reject) => {
      const outcomes: unknown[] = []
      instance.onerror = error => {
        instance.terminate()
        reject(error)
      }
      instance.onmessage = ({ data }) => {
        if (data.failed) {
          instance.terminate()
          reject(new Error('Could not solve in Wasm'))
          return
        }
        outcomes.push(data.outcome)
        if (outcomes.length === inputs.length) {
          instance.terminate()
          resolve(outcomes)
        } else {
          instance.postMessage(inputs[outcomes.length])
        }
      }
      instance.postMessage(inputs[0])
    })
  }, { url: worker.url(), inputs: fixtures.map(({ input }) => input) })
  expect(results).toEqual(fixtures.map(({ expected }) => expected))
  expect(uploads).toHaveLength(0)
})

test('explains unsupported Wasm without starting analysis', async ({ page }) => {
  await page.addInitScript(() => { WebAssembly.validate = () => false })
  await page.goto('/')
  await expect(page.getByRole('alert')).toHaveText('This browser cannot run the on-device solver.')
  await expect(page.getByRole('button', { name: 'Analyze spot' })).toBeDisabled()
  await expect(page.getByRole('button', { name: 'Retry analysis' })).toHaveCount(0)
})

test('keeps the entered spot when the worker fails and retries locally', async ({ page }) => {
  await page.addInitScript(() => {
    const original = window.Worker
    window.Worker = class extends original {
      constructor() {
        window.Worker = original
        throw new Error('Test worker startup failure')
      }
    }
  })
  await page.goto('/')
  await page.getByLabel('Earlier discards').fill('Ac')
  await page.getByRole('button', { name: 'Analyze spot' }).click()
  await expect(page.getByRole('alert')).toHaveText('The on-device solver could not run. Try again.')
  await expect(page.getByLabel('Earlier discards')).toHaveValue('Ac')
  await page.getByRole('button', { name: 'Retry analysis' }).click()
  await expect(page.getByText('You act second')).toBeVisible()
})

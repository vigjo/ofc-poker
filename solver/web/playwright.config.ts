import { delimiter } from 'node:path'
import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  workers: 1,
  use: { baseURL: 'http://127.0.0.1:8788' },
  projects: [
    { name: 'chromium', use: { browserName: 'chromium' } },
    { name: 'webkit', use: { browserName: 'webkit' } },
  ],
  webServer: {
    command: `java -cp "../target/classes${delimiter}../target/dependency/*" poker.ofc.study.StudyServer dist 8788`,
    url: 'http://127.0.0.1:8788',
    reuseExistingServer: false,
  },
})

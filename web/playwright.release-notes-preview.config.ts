import { defineConfig } from '@playwright/test'
import config from './playwright.config'

export default defineConfig({
  ...config,
  testDir: './test',
  testMatch: 'release-notes-preview.browser.ts',
  webServer: undefined,
})

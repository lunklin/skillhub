import { expect, test } from '@playwright/test'
import { setEnglishLocale } from './helpers/auth-fixtures'

test.beforeEach(async ({ page }) => {
  await setEnglishLocale(page)
})

test('opens the guide from the desktop footer and preserves the publish login gate', async ({ page }) => {
  await page.goto('/')
  const guideLink = page.getByRole('contentinfo').getByRole('link', { name: 'Operation guide' })
  await guideLink.focus()
  await guideLink.press('Enter')

  await expect(page).toHaveURL(/\/operation-guide$/)
  await expect(page.getByRole('heading', { name: 'Operation guide', level: 1 })).toBeVisible()

  const publishSection = page.getByRole('region', { name: 'Submit a skill and track progress' })
  await publishSection.getByRole('link', { name: 'Publish Skill' }).click()
  await expect(page).toHaveURL(/\/login\?returnTo=%2Fdashboard%2Fpublish$/)
})

test('fits a mobile screen after direct navigation and reload', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  await page.getByRole('contentinfo').getByRole('link', { name: 'Operation guide' }).click()
  await expect(page).toHaveURL(/\/operation-guide$/)

  await page.goto('/operation-guide')
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Install and check the skill' })).toBeVisible()
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
})

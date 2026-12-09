import { expect, test } from '@playwright/test'
import { setEnglishLocale } from './helpers/auth-fixtures'

for (const { name, width, height } of [
  { name: 'desktop', width: 1440, height: 900 },
  { name: 'mobile', width: 390, height: 844 },
]) {
  test(`opens the empty release notes from the ${name} footer and keeps the direct URL working`, async ({ page }) => {
    await setEnglishLocale(page)
    await page.setViewportSize({ width, height })
    await page.goto('/')

    const footer = page.getByRole('contentinfo')
    const link = footer.getByRole('link', { name: 'Release notes' })
    await expect(footer.getByRole('link', { name: 'Operation guide' })).toHaveAttribute('href', '/operation-guide')
    await expect(footer.getByRole('link', { name: 'Privacy Policy' })).toHaveAttribute('href', '/privacy')
    await expect(footer.getByRole('link', { name: 'Terms of Service' })).toHaveAttribute('href', '/terms')

    if (name === 'desktop') {
      await link.focus()
      await link.press('Enter')
    } else {
      await link.click()
    }

    const title = page.getByRole('heading', { level: 1, name: 'Release notes' })
    const empty = page.getByText('No release announcements yet')
    await expect(page).toHaveURL(/\/release-notes$/)
    await expect(title).toBeVisible()
    await expect(empty).toBeVisible()

    await page.goto('/release-notes')
    await expect(empty).toBeVisible()
    await page.reload()
    await expect(title).toBeVisible()
    await expect(empty).toBeVisible()
    await expect(page.getByRole('article')).toHaveCount(0)
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  })
}

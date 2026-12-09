import { expect, test } from '@playwright/test'

test.use({ timezoneId: 'America/Los_Angeles' })

for (const scenario of [
  {
    name: 'desktop', width: 1440, height: 900, locale: 'en',
    title: 'Release notes', latest: 'Latest release',
    dates: ['December 9, 2026', 'December 2, 2026'],
    summaries: [
      'Preview example: Open release notes from the site footer.',
      'Preview example: Improved summaries in skill search results.',
    ],
  },
  {
    name: 'mobile', width: 390, height: 844, locale: 'zh',
    title: '版本更新', latest: '最新版本',
    dates: ['2026年12月9日', '2026年12月2日'],
    summaries: ['示範公告：可從頁尾查看版本更新。', '示範公告：改善技能搜尋結果的摘要。'],
  },
]) {
  test(`shows both preview announcements on ${scenario.name}`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width: scenario.width, height: scenario.height })
    await page.addInitScript(locale => localStorage.setItem('i18nextLng', locale), scenario.locale)
    await page.goto('/')
    await page.getByRole('contentinfo').getByRole('link', { name: scenario.title }).click()
    await expect(page).toHaveURL(/\/release-notes$/)

    const articles = page.getByRole('article')
    await expect(articles.getByRole('heading', { level: 2 })).toHaveText(['v0.0.2-preview', 'v0.0.1-preview'])

    await page.goto('/release-notes')
    await expect(articles).toHaveCount(2)
    await page.reload()
    await expect(page.getByRole('heading', { level: 1, name: scenario.title })).toBeVisible()
    await expect(articles.getByRole('heading', { level: 2 })).toHaveText(['v0.0.2-preview', 'v0.0.1-preview'])
    await expect(articles.first().getByText(scenario.latest)).toBeVisible()
    await expect(articles.last().getByText(scenario.latest)).toHaveCount(0)
    await expect(articles.locator('time')).toHaveText(scenario.dates)
    await expect(articles.locator('time').first()).toHaveAttribute('datetime', '2026-12-09')
    await expect(articles.locator('time').last()).toHaveAttribute('datetime', '2026-12-02')
    await expect(articles.locator('p[lang]')).toHaveText(scenario.summaries)
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(scenario.width)

    const screenshot = await page.screenshot({ path: testInfo.outputPath(`release-notes-${scenario.name}.png`), fullPage: true })
    await testInfo.attach(`${scenario.name} release announcements`, { body: screenshot, contentType: 'image/png' })
  })
}

test('keeps the direct release notes URL available when site presentation hides the footer', async ({ page }) => {
  await page.setExtraHTTPHeaders({ 'X-SkillHub-Preview-Footer': 'hidden' })
  await page.addInitScript(() => localStorage.setItem('i18nextLng', 'en'))
  const settings = page.waitForResponse(response => response.url().endsWith('/api/v1/site-presentation') && response.ok())
  await page.goto('/')
  const response = await settings
  expect((await response.json()).data.settings.sections.footer.enabled).toBe(false)
  await expect(page.getByRole('contentinfo')).toHaveCount(0)

  await page.goto('/release-notes')
  await expect(page.getByRole('heading', { level: 1, name: 'Release notes' })).toBeVisible()
  await expect(page.getByRole('contentinfo')).toHaveCount(0)
})

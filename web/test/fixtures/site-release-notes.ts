import type { SiteReleaseNote } from '@/i18n/site-release-notes'

export const siteReleaseNotes: readonly SiteReleaseNote[] = [
  {
    version: 'v0.0.1-preview',
    publishedAt: '2026-12-02',
    summary: {
      zh: '示範公告：改善技能搜尋結果的摘要。',
      en: 'Preview example: Improved summaries in skill search results.',
    },
  },
  {
    version: 'v0.0.2-preview',
    publishedAt: '2026-12-09',
    summary: {
      zh: '示範公告：可從頁尾查看版本更新。',
      en: 'Preview example: Open release notes from the site footer.',
    },
  },
]

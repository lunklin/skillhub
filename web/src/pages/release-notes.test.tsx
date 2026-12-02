/** @vitest-environment jsdom */
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { SiteReleaseNote } from '@/i18n/site-release-notes'
import i18n from '@/i18n/config'
import { ReleaseNotesPage } from './release-notes'

const { notes } = vi.hoisted(() => {
  const notes: SiteReleaseNote[] = []
  return { notes }
})

vi.mock('@/i18n/site-release-notes', () => ({ siteReleaseNotes: notes }))

afterEach(() => {
  cleanup()
  notes.length = 0
})

describe('site release notes', () => {
  it('shows the empty state until there is a published announcement', async () => {
    await i18n.changeLanguage('zh')
    render(<ReleaseNotesPage />)

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('版本更新')
    expect(screen.getByText('目前沒有版本公告')).toBeTruthy()
    expect(screen.queryByRole('heading', { level: 2 })).toBeNull()
  })

  it('places a newer announcement first and retains older entries', async () => {
    await i18n.changeLanguage('en')
    notes.push(
      {
        version: 'v1.9.0',
        publishedAt: '2026-12-02T08:00:00Z',
        content: { en: { changes: ['Search was improved.'] }, zh: { changes: ['改善搜尋。'] } },
      },
      {
        version: 'v1.10.0',
        publishedAt: '2026-12-02T10:00:00Z',
        content: {
          en: { changes: ['Added the operation guide.'], action: 'Follow the updated setup steps.' },
          zh: { changes: ['加入操作說明。'] },
        },
      },
    )

    render(<ReleaseNotesPage />)

    const [latest, previous] = screen.getAllByRole('article')
    expect(within(latest).getByRole('heading', { name: 'v1.10.0' })).toBeTruthy()
    expect(within(latest).getByText('Latest release')).toBeTruthy()
    expect(within(latest).getByText('Added the operation guide.')).toBeTruthy()
    expect(within(latest).getByText('Follow the updated setup steps.')).toBeTruthy()
    expect(latest.querySelector('time')?.dateTime).toBe('2026-12-02T10:00:00Z')
    expect(within(previous).getByRole('heading', { name: 'v1.9.0' })).toBeTruthy()
    expect(within(previous).queryByText('Latest release')).toBeNull()
  })

  it('has unique version numbers and parseable UTC timestamps in the published data', async () => {
    const { siteReleaseNotes } = await vi.importActual<typeof import('@/i18n/site-release-notes')>('@/i18n/site-release-notes')
    expect(new Set(siteReleaseNotes.map(note => note.version)).size).toBe(siteReleaseNotes.length)

    for (const note of siteReleaseNotes) {
      expect(note.version.trim()).toBeTruthy()
      expect(note.publishedAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/)
      expect(new Date(note.publishedAt).toISOString()).toBe(note.publishedAt.replace(/Z$/, '.000Z'))
    }
  })
})

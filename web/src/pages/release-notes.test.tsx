/** @vitest-environment jsdom */
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import i18n from '@/i18n/config'
import type { SiteReleaseNote } from '@/i18n/site-release-notes'
import { siteReleaseNotes as previewNotes } from '../../test/fixtures/site-release-notes'
import { ReleaseNotesPage } from './release-notes'

const { notes } = vi.hoisted(() => ({ notes: new Array<SiteReleaseNote>() }))

vi.mock('@/i18n/site-release-notes', () => ({ siteReleaseNotes: notes }))

afterEach(() => {
  cleanup()
  notes.length = 0
  vi.unstubAllEnvs()
})

describe('site release notes', () => {
  it('keeps the production announcement list empty for this trial', async () => {
    const actual = await vi.importActual<typeof import('@/i18n/site-release-notes')>('@/i18n/site-release-notes')
    expect(actual.siteReleaseNotes).toEqual([])
  })

  it('shows the Chinese empty state when there are no announcements', async () => {
    await i18n.changeLanguage('zh')
    render(<ReleaseNotesPage />)

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('版本更新')
    expect(screen.getByText('目前沒有版本公告')).toBeTruthy()
    expect(screen.queryByRole('article')).toBeNull()
  })

  it('highlights the latest release and preserves both dates west of UTC', async () => {
    vi.stubEnv('TZ', 'America/Los_Angeles')
    expect(new Date('2026-12-09T00:00:00Z').getDate()).toBe(8)
    await i18n.changeLanguage('en')
    notes.push(...previewNotes)
    render(<ReleaseNotesPage />)

    const [latest, previous] = screen.getAllByRole('article')
    expect(screen.getAllByRole('heading', { level: 2 }).map(heading => heading.textContent)).toEqual([
      'v0.0.2-preview',
      'v0.0.1-preview',
    ])
    expect(within(latest).getByText('Latest release')).toBeTruthy()
    expect(within(latest).getByText('Preview example: Open release notes from the site footer.')).toBeTruthy()
    expect(within(latest).getByText('December 9, 2026').getAttribute('datetime')).toBe('2026-12-09')
    expect(within(previous).queryByText('Latest release')).toBeNull()
    expect(within(previous).getByText('Preview example: Improved summaries in skill search results.')).toBeTruthy()
    expect(within(previous).getByText('December 2, 2026').getAttribute('datetime')).toBe('2026-12-02')
  })

  it('keeps the interface localized and marks the language of fallback summaries', async () => {
    await i18n.changeLanguage('ko')
    notes.push(...previewNotes)
    render(<ReleaseNotesPage />)

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('릴리스 노트')
    expect(screen.getByText('최신 버전')).toBeTruthy()
    expect(screen.getByText('Preview example: Open release notes from the site footer.').getAttribute('lang')).toBe('en')
  })
})

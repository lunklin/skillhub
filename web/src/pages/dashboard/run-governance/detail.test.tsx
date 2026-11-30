// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { act, cleanup, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { runApi } from '@/features/run-governance/run-api'
import { readRunSearch } from '@/features/run-governance/search'
import { runUtcInstant, runWallTime } from '@/features/run-governance/time'
import i18n from '@/i18n/config'
import { RunDetailPanel } from './detail'
import { RunSummaryPanel } from './results'

vi.mock('@tanstack/react-router', () => ({ Link: ({ children }: { children: React.ReactNode }) => <a>{children}</a> }))

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

it('removes previously displayed Run and feedback after an authorization error on refetch', async () => {
  await i18n.changeLanguage('en')
  let revoked = false
  vi.stubGlobal('fetch', vi.fn(async (input: string) => {
    const isDetail = new URL(input, 'http://test.invalid').pathname.endsWith('/runs/source/run')
    const status = isDetail && !revoked ? 200 : 404
    const data = status === 200 ? {
      run: { actor: { kind: 'person', id: 'synthetic-person' } },
      feedback: { items: [{ feedbackId: '1', summary: 'Synthetic feedback' }], total: 1 },
    } : undefined
    return new Response(JSON.stringify({ code: status === 200 ? 0 : status, data }), {
      status, headers: { 'Content-Type': 'application/json' },
    })
  }))
  const client = new QueryClient()
  render(<QueryClientProvider client={client}>
    <RunDetailPanel actor="editor" registry="test" sourceId="source" runId="run" search={{}} />
  </QueryClientProvider>)
  expect(await screen.findByText(/synthetic-person/)).toBeTruthy()
  expect(await screen.findByText('Synthetic feedback')).toBeTruthy()

  revoked = true
  await act(() => client.refetchQueries({ queryKey: runApi.detail('editor', 'test', 'source', 'run', 0).queryKey }))
  expect((await screen.findByRole('alert')).textContent).toContain('This record is unavailable.')
  expect(screen.queryByText(/synthetic-person/)).toBeNull()
  expect(screen.queryByText('Synthetic feedback')).toBeNull()
})

it('displays visible sources and withholds distribution when the report is suppressed', async () => {
  await i18n.changeLanguage('en')
  const { rerender } = render(<RunSummaryPanel summary={{ bySource: { 'source-a': 2, 'source-b': 3 } }} />)
  expect(screen.getByText('Runs by source')).toBeTruthy()
  expect(screen.getByText('source-a')).toBeTruthy()
  expect(screen.getByText('source-b')).toBeTruthy()
  rerender(<RunSummaryPanel summary={{ disclosure: 'suppressed' }} />)
  expect(screen.queryByText('Runs by source')).toBeNull()
})

it('preserves catalog punctuation in fixed filters and flags invalid versions', () => {
  const search = { assetType: 'agent', stableId: 'asset:1' }
  expect(readRunSearch({ ...search, immutableVersionId: 'rev:1+build' }).immutableVersionId).toBe('rev:1+build')
  expect(readRunSearch({ ...search, immutableVersionId: 'latest' }).invalidFilter).toBe(true)
  expect(readRunSearch({ ...search, immutableVersionId: 'rev~1' }).invalidFilter).toBe(true)
})

it('converts enterprise day boundaries to UTC and rejects ambiguous wall times', () => {
  expect(runUtcInstant('2026-12-01T00:00', 'Asia/Shanghai')).toBe('2026-11-30T16:00:00.000Z')
  expect(runWallTime('2026-11-30T16:00:00Z', 'Asia/Shanghai')).toBe('2026-12-01T00:00:00')
  expect(runUtcInstant('2026-03-08T02:30', 'America/New_York')).toBeUndefined()
  expect(runUtcInstant('2026-11-01T01:30', 'America/New_York')).toBeUndefined()
})

// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { createMemoryHistory, createRouter, Outlet, RouterProvider } from '@tanstack/react-router'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { router } from '@/app/router'
import i18n from '@/i18n/config'

vi.mock('@/app/layout', () => ({ Layout: () => <Outlet /> }))
vi.mock('@/features/auth/use-auth', () => ({
  useAuth: () => ({ user: { userId: 'synthetic-editor' }, isLoading: false }),
}))
vi.mock('@/api/client', async importOriginal => ({
  ...await importOriginal<typeof import('@/api/client')>(),
  getCurrentUser: async () => ({ userId: 'synthetic-editor' }),
}))

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function mount(search: string) {
  const runRequests: URL[] = []
  vi.stubGlobal('fetch', vi.fn(async (input: string) => {
    const url = new URL(input, 'http://test.invalid')
    let data: unknown
    if (url.pathname.endsWith('/assets/capabilities')) {
      data = { registryId: 'fixture', draftNamespaces: [] }
    } else {
      runRequests.push(url)
      if (url.pathname.endsWith('/runs/summary')) data = { disclosure: 'detail', runCount: 0 }
      if (url.pathname.endsWith('/runs')) data = { items: [], total: 0, size: 20 }
    }
    return new Response(JSON.stringify({ code: 0, data }), { headers: { 'Content-Type': 'application/json' } })
  }))
  const history = renderRunRoute('/dashboard/runs?' + search)
  return { history, runRequests }
}

function renderRunRoute(path: string) {
  const history = createMemoryHistory({ initialEntries: [path] })
  const testRouter = createRouter({ routeTree: router.routeTree, parseSearch: router.options.parseSearch, history })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={testRouter} /></QueryClientProvider>)
  return history
}

it.each([
  'assetType=agent&stableId=asset-1&immutableVersionId=latest',
  'sourceId=bad%20id',
  'evidence=bad',
  'state=bad',
  'actorId=bad%20id',
  'from=2026-02-30T00%3A00%3A00Z&to=2026-03-03T00%3A00%3A00Z',
])('preserves invalid URL filters and suppresses Run requests for %s', async search => {
  await i18n.changeLanguage('en')
  const { history, runRequests } = mount(search)
  expect(await screen.findByRole('alert')).toBeTruthy()
  for (const [key, value] of new URLSearchParams(search)) {
    expect(new URLSearchParams(history.location.search).get(key)).toBe(value)
  }
  expect(runRequests).toEqual([])
})

it('shows the invalid version and queries the corrected exact value after applying', async () => {
  await i18n.changeLanguage('en')
  const { runRequests } = mount('assetType=agent&stableId=asset-1&immutableVersionId=latest')
  expect(await screen.findByRole('alert')).toBeTruthy()
  const field = screen.getByDisplayValue('latest')
  fireEvent.change(field, { target: { value: 'rev:1+build' } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
  await waitFor(() => {
    const list = runRequests.find(url => url.pathname.endsWith('/runs'))
    expect(list?.searchParams.get('immutableVersionId')).toBe('rev:1+build')
  })
  expect(screen.queryByRole('alert')).toBeNull()
})

it.each(['1.0', '1e3', '1.2', '9007199254740993'])('sends the exact ID from a direct URL for %s', async versionId => {
  await i18n.changeLanguage('en')
  const { runRequests } = mount('assetType=agent&stableId=asset-1&immutableVersionId=' + versionId)
  await waitFor(() => {
    const list = runRequests.find(url => url.pathname.endsWith('/runs'))
    expect(list?.searchParams.get('immutableVersionId')).toBe(versionId)
  })
  expect(screen.queryByRole('alert')).toBeNull()
})

it.each(['evidence=__any__', 'state=__any__', 'stableId=asset&immutableVersionId=latest'])(
  'sends no request when unchanged invalid filters are applied for %s', async search => {
    await i18n.changeLanguage('en')
    const { history, runRequests } = mount(search)
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
    await waitFor(() => {
      const current = new URLSearchParams(history.location.search)
      for (const [key, value] of new URLSearchParams(search)) expect(current.get(key)).toBe(value)
      expect(screen.getByRole('alert')).toBeTruthy()
      expect(runRequests).toEqual([])
    })
  },
)

it('keeps each untouched time bound when correcting a version and converts only the edited bound', async () => {
  await i18n.changeLanguage('en')
  const from = '2026-11-30T08:00:00.500Z'
  const to = '2026-11-30T09:00:00.500Z'
  const { runRequests } = mount(new URLSearchParams({
    assetType: 'skill', stableId: 'asset', immutableVersionId: 'latest', from, to,
  }).toString())
  await screen.findByRole('alert')
  fireEvent.change(screen.getByLabelText('Immutable version ID'), { target: { value: '1.0' } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
  await waitFor(() => {
    const list = runRequests.find(url => url.pathname.endsWith('/runs'))
    expect(list?.searchParams.get('from')).toBe(from)
    expect(list?.searchParams.get('to')).toBe(to)
  })
  fireEvent.change(screen.getByLabelText(/To \(UTC/), { target: { value: '2026-11-30T10:00' } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
  await waitFor(() => {
    const list = runRequests.find(url => url.pathname.endsWith('/runs')
      && url.searchParams.get('to') === '2026-11-30T10:00:00.000Z')
    expect(list?.searchParams.get('from')).toBe(from)
  })
})

it('withholds a previously visible Run list while access is revalidated', async () => {
  await i18n.changeLanguage('en')
  const runId = 'fixture-run'
  let revoked = false
  let finishList: ((response: Response) => void) | undefined
  vi.stubGlobal('fetch', vi.fn(async (input: string) => {
    const { pathname } = new URL(input, 'http://test.invalid')
    let data: unknown
    if (pathname.endsWith('/capabilities')) data = { registryId: 'fixture', draftNamespaces: [] }
    else if (pathname.endsWith('/runs/summary')) data = { disclosure: 'detail', runCount: 1 }
    else if (pathname.endsWith('/sources')) data = { items: [], total: 0 }
    else if (pathname.endsWith('/runs')) {
      if (revoked) return new Promise<Response>(resolve => { finishList = resolve })
      data = { items: [{ runRef: { sourceId: 'fixture', runId }, state: 'succeeded' }], total: 1 }
    }
    return Response.json({ code: 0, data })
  }))
  const history = renderRunRoute('/dashboard/runs')
  expect(await screen.findByRole('link', { name: runId })).toBeTruthy()
  await act(async () => history.push('/dashboard/runs?view=sources'))
  expect(screen.queryByRole('link', { name: runId })).toBeNull()

  revoked = true
  await act(async () => history.push('/dashboard/runs'))
  await waitFor(() => expect(finishList).toBeDefined())
  expect(screen.queryByRole('link', { name: runId })).toBeNull()
  await act(async () => { finishList?.(Response.json({ code: 403, data: null }, { status: 403 })) })
  expect(await screen.findByRole('alert')).toBeTruthy()
  expect(screen.queryByRole('link', { name: runId })).toBeNull()
})

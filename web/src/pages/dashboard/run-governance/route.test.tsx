// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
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
  const history = createMemoryHistory({ initialEntries: ['/dashboard/runs?' + search] })
  const testRouter = createRouter({ routeTree: router.routeTree, history })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={testRouter} /></QueryClientProvider>)
  return { history, runRequests }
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

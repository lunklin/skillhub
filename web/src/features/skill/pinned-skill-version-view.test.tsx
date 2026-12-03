/** @vitest-environment jsdom */
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createMemoryHistory, createRootRoute, createRoute, createRouter, RouterProvider } from '@tanstack/react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { parseApplicationSearch } from '@/app/router-search'
import { buildSuiteReturnTo } from '@/features/suite/suite-navigation'
import { PinnedSkillVersionView } from './pinned-skill-version-view'

vi.mock('react-i18next', async importOriginal => ({
  ...await importOriginal<typeof import('react-i18next')>(),
  useTranslation: () => ({ t: (key: string) => key }),
}))
vi.mock('@/features/auth/use-auth', () => ({ useAuth: () => ({ user: null, isLoading: true }) }))

afterEach(cleanup)

const suiteContexts = [
  ['/suite/team/guide', undefined],
  ['/dashboard/suites/team/guide', 'members'],
  ['/dashboard/suites/team/guide', 'versions'],
] as const

const cases = suiteContexts.flatMap(([pathname, tab]) =>
  ['1.0.0', '1', '1.0', 'true', 'null', '1e3', 'rc+1'].map(version => ({
    returnTo: buildSuiteReturnTo('team', 'guide', version, tab),
    pathname,
    search: tab ? { version, tab } : { version },
  })),
)

it.each([
  ...cases,
  { returnTo: '//example.test/dashboard/suites/team/guide', pathname: '/search', search: {} },
])('returns from a fixed Skill version to $returnTo with its navigation context', async ({ returnTo, pathname, search }) => {
  const root = createRootRoute()
  const route = createRoute({
    getParentRoute: () => root,
    path: '/',
    component: () => <PinnedSkillVersionView namespace="team" slug="sample" version="1.0.0" skillVersionId={42} returnTo={returnTo} />,
  })
  const destination = createRoute({ getParentRoute: () => root, path: pathname, component: () => null })
  const router = createRouter({
    routeTree: root.addChildren([route, destination]),
    history: createMemoryHistory({ initialEntries: ['/'] }),
    parseSearch: parseApplicationSearch,
  })

  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )

  fireEvent.click(await screen.findByRole('link', { name: 'skillDetail.back' }))
  await waitFor(() => {
    expect(router.state.location.pathname).toBe(pathname)
    expect(router.state.location.search).toEqual(search)
  })
})

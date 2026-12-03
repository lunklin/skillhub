/** @vitest-environment jsdom */
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createMemoryHistory, createRootRoute, createRoute, createRouter, RouterProvider } from '@tanstack/react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { PinnedSkillVersionView } from './pinned-skill-version-view'

vi.mock('react-i18next', async importOriginal => ({
  ...await importOriginal<typeof import('react-i18next')>(),
  useTranslation: () => ({ t: (key: string) => key }),
}))
vi.mock('@/features/auth/use-auth', () => ({ useAuth: () => ({ user: null, isLoading: true }) }))

afterEach(cleanup)

it.each([
  ['/suite/team/guide?version=1.0.0', '/suite/team/guide', { version: '1.0.0' }],
  ['/dashboard/suites/team/guide?version=1.0.0&tab=members', '/dashboard/suites/team/guide', { version: '1.0.0', tab: 'members' }],
  ['/dashboard/suites/team/guide?version=1.0.0&tab=versions', '/dashboard/suites/team/guide', { version: '1.0.0', tab: 'versions' }],
  ['//example.test/dashboard/suites/team/guide', '/search', {}],
])('returns from a fixed Skill version to %s with its navigation context', async (returnTo, pathname, search) => {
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

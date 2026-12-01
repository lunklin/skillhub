// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryHistory, createRouter, Outlet, RouterProvider } from '@tanstack/react-router'
import { focusManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { router } from '@/app/router'
import i18n from '@/i18n/config'
import { versionInput } from './draft-fields'

const { session } = vi.hoisted(() => ({ session: { user: { userId: 'synthetic-user' } } }))

vi.mock('@/app/layout', () => ({ Layout: () => <Outlet /> }))
vi.mock('@/features/auth/use-auth', () => ({ useAuth: () => ({
  user: session.user,
  isLoading: false,
}) }))
vi.mock('@/api/client', async importOriginal => ({
  ...await importOriginal<typeof import('@/api/client')>(),
  getCurrentUser: async () => session.user,
}))

const assetRef = { registryId: 'synthetic', assetType: 'skill', stableId: '9007199254740993' }
const versionRef = { assetRef, immutableVersionId: '9007199254740995' }
const asset = {
  assetRef, namespace: 'demo', name: 'Synthetic skill', businessCategory: null,
  creatorId: 'synthetic-user', ownerId: 'synthetic-user', maintainerIds: ['synthetic-user'],
  risk: null, visibility: 'PRIVATE', sourceMode: 'native_registry', authorityId: 'synthetic',
  approvedVersionRef: null, sourceHealth: { state: 'unverified', observedRevision: null, checkedAt: null },
  state: 'ungoverned', canDraft: false, nativeLocation: { slug: 'synthetic-skill', version: null }, externalAssetId: null,
}
const version = {
  versionRef, resolvedVersion: '1.0.0', governanceState: 'ungoverned', nativeState: 'PUBLISHED',
  sourceSnapshot: { externalRevision: null, packageFingerprint: null, complianceSnapshotDigest: null },
  testEvidenceRefs: [], descriptor: null, revision: null,
}
const summary = {
  total: 1, byType: { skill: 1 }, byState: { ungoverned: 1 }, byOwner: {}, ownerUnassigned: 0, pendingDependencies: null,
}

it('compares draft relations by structure when formatting changes', () => {
  const relations = [{ to: { ...versionRef, assetRef: { ...assetRef, assetType: 'skill' as const } },
    kind: 'requires' as const, role: 'entry', required: true }]
  const data = new FormData()
  data.set('resolvedVersion', '1.0.0')
  data.set('description', 'Draft')
  data.set('edges', JSON.stringify(relations, null, 4))
  expect(versionInput(data, false, 'agent', { resolvedVersion: '1.0.0', edges: relations })?.edges).toBeUndefined()
  data.set('edges', '[]')
  expect(versionInput(data, false, 'agent', { resolvedVersion: '1.0.0', edges: relations })?.edges).toEqual([])
})

function envelope(data: unknown, status = 200) {
  return new Response(JSON.stringify({ code: status === 200 ? 0 : status, data }), {
    status, headers: { 'Content-Type': 'application/json' },
  })
}

function renderAt(url: string) {
  const history = createMemoryHistory({ initialEntries: [url] })
  const testRouter = createRouter({ routeTree: router.routeTree, parseSearch: router.options.parseSearch, history })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 30_000 } } })
  render(<QueryClientProvider client={client}><RouterProvider router={testRouter} /></QueryClientProvider>)
  return history
}

describe('asset catalog routes', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('en')
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', { configurable: true, value: vi.fn() })
  })

  afterEach(() => {
    cleanup()
    focusManager.setFocused(undefined)
    Reflect.deleteProperty(HTMLElement.prototype, 'scrollIntoView')
    vi.unstubAllGlobals()
  })

  it('applies filters, navigates to an exact native asset and reads its fixed version', async () => {
    const requested: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (input: string) => {
      const url = new URL(input, 'http://test.invalid')
      requested.push(url.pathname + url.search)
      const prefix = '/api/v1/governance/assets'
      if (url.pathname === `${prefix}/capabilities`) {
        return envelope({ registryId: 'synthetic', draftNamespaces: [], externalAuthorities: [] })
      }
      if (url.pathname === `${prefix}/summary`) return envelope(summary)
      if (url.pathname === prefix) return envelope({ items: [asset], total: 1, page: 0, size: 20 })
      if (url.pathname === `${prefix}/skill/${assetRef.stableId}`) return envelope(asset)
      if (url.pathname === `${prefix}/skill/${assetRef.stableId}/versions`) {
        return envelope({ items: [version], total: 1, page: 0, size: 20 })
      }
      if (url.pathname === `${prefix}/skill/${assetRef.stableId}/versions/${versionRef.immutableVersionId}`) return envelope(version)
      throw new Error(`Unexpected path: ${url.pathname}`)
    }))
    const history = renderAt('/dashboard/assets')

    expect(await screen.findByRole('heading', { name: 'Overview' })).toBeTruthy()
    fireEvent.change(screen.getByRole('searchbox', { name: 'Search' }), { target: { value: 'Synthetic' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }))
    const entry = await screen.findByRole('link', { name: asset.name })
    expect(requested).toContain('/api/v1/governance/assets?q=Synthetic&page=0')
    expect(requested).toContain('/api/v1/governance/assets/summary?q=Synthetic')
    expect(entry.getAttribute('href')).toBe(`/dashboard/assets/skill/${assetRef.stableId}`)
    // Follow the rendered link with memory history; jsdom cannot navigate documents.
    await act(async () => history.push(`/dashboard/assets/skill/${assetRef.stableId}`))
    expect(await screen.findByRole('heading', { name: asset.name })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Open Skill' }).getAttribute('href')).toBe('/space/demo/synthetic-skill')
    const choice = await screen.findByRole('link', { name: version.resolvedVersion })
    const href = choice.getAttribute('href') ?? ''
    expect(href).toContain(versionRef.immutableVersionId)
    await act(async () => history.push(href))
    expect(await screen.findByRole('heading', { name: version.resolvedVersion })).toBeTruthy()
    expect(screen.getByText(versionRef.immutableVersionId)).toBeTruthy()
    expect(screen.getByText('Published')).toBeTruthy()
  })

  it('revalidates a recently visited asset and version on return from Runs', async () => {
    const path = `/dashboard/assets/skill/${assetRef.stableId}?versionId=${versionRef.immutableVersionId}`
    const root = `/api/v1/governance/assets/skill/${assetRef.stableId}`
    let revoked = false
    let finishAsset: ((response: Response) => void) | undefined
    vi.stubGlobal('fetch', vi.fn(async (input: string) => {
      const url = new URL(input, 'http://test.invalid')
      if (url.pathname.endsWith('/capabilities')) {
        return envelope({ registryId: 'synthetic', draftNamespaces: [], externalAuthorities: [] })
      }
      if (url.pathname === root) {
        return revoked ? new Promise<Response>(resolve => { finishAsset = resolve }) : envelope(asset)
      }
      if (url.pathname === `${root}/versions`) return envelope({ items: [version], total: 1, page: 0, size: 20 })
      if (url.pathname === `${root}/versions/${versionRef.immutableVersionId}`) {
        return revoked ? envelope(null, 404) : envelope(version)
      }
      if (url.pathname.endsWith('/dependencies')) return envelope({ items: [], total: 0 })
      if (url.pathname.endsWith('/feedback/options')) return envelope([], 403)
      if (url.pathname.includes('/feedback/versions/')) return envelope({ items: [] })
      if (url.pathname.endsWith('/runs/summary')) return envelope({ disclosure: 'detail', runCount: 0 })
      if (url.pathname.endsWith('/runs')) return envelope({ items: [], total: 0 })
      throw new Error(`Unexpected path: ${url.pathname}`)
    }))

    const history = renderAt(path)
    expect(await screen.findByRole('heading', { name: version.resolvedVersion })).toBeTruthy()
    const runLink = screen.getAllByRole('link').find(link =>
      link.getAttribute('href')?.includes(`immutableVersionId=`) && link.getAttribute('href')?.includes(versionRef.immutableVersionId))
    const href = runLink?.getAttribute('href')
    if (!href) throw new Error('Expected a fixed-version Run link')
    await act(async () => history.push(href))
    expect(await screen.findByRole('heading', { name: 'Runs and feedback' })).toBeTruthy()

    revoked = true
    await act(async () => history.push(path))
    await waitFor(() => expect(finishAsset).toBeDefined())
    expect(screen.queryByRole('heading', { name: asset.name })).toBeNull()
    expect(screen.queryByRole('heading', { name: version.resolvedVersion })).toBeNull()
    await act(async () => { finishAsset?.(envelope(null, 404)) })
    expect(await screen.findByRole('alert')).toBeTruthy()
    expect(screen.queryByRole('heading', { name: version.resolvedVersion })).toBeNull()
  })

  it('opens an authorized deleted version without exposing a native content link', async () => {
    const root = `/api/v1/governance/assets/skill/${assetRef.stableId}`
    vi.stubGlobal('fetch', vi.fn(async (input: string) => {
      const { pathname } = new URL(input, 'http://test.invalid')
      if (pathname.endsWith('/capabilities')) {
        return envelope({ registryId: 'synthetic', draftNamespaces: [], externalAuthorities: [] })
      }
      if (pathname === root) return envelope(null, 404)
      if (pathname === `${root}/versions/${versionRef.immutableVersionId}`) {
        return envelope({ ...version, nativeState: 'DELETED' })
      }
      if (pathname.endsWith('/dependencies')) return envelope({ items: [], total: 0 })
      if (pathname.endsWith('/feedback/options')) return envelope([], 403)
      if (pathname.includes('/feedback/versions/')) return envelope({ items: [] })
      throw new Error(`Unexpected path: ${pathname}`)
    }))

    renderAt(`/dashboard/assets/skill/${assetRef.stableId}?versionId=${versionRef.immutableVersionId}`)
    expect(await screen.findByRole('heading', { name: version.resolvedVersion })).toBeTruthy()
    expect(screen.getByText('Deleted')).toBeTruthy()
    expect(screen.getByText(versionRef.immutableVersionId)).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'Open Skill' })).toBeNull()
    expect(screen.getAllByRole('link').some(link =>
      link.getAttribute('href')?.includes(versionRef.immutableVersionId))).toBe(true)
  })

  it.each([
    { scenario: 'on the original version', switchVersion: false, expectedVersion: 'draft-v2', expectedHeading: 'unsaved-v2' },
    { scenario: 'after switching versions', switchVersion: true, expectedVersion: 'draft-v3', expectedHeading: 'Selected version' },
  ])('preserves edits and completes a pending save across reauthorization $scenario', async ({
    switchVersion, expectedVersion, expectedHeading,
  }) => {
    const ref = { registryId: 'synthetic', assetType: 'agent', stableId: 'draft-agent' }
    const draftRef = { assetRef: ref, immutableVersionId: 'draft-v1' }
    const editable = { ...asset, assetRef: ref, sourceMode: 'descriptor', canDraft: true, nativeLocation: null }
    const draft = { ...version, versionRef: draftRef, governanceState: 'draft', nativeState: null,
      revision: 1, edges: [], descriptor: { description: 'Saved description' } }
    const saved = { ...draft, versionRef: { assetRef: ref, immutableVersionId: 'draft-v2' }, resolvedVersion: 'unsaved-v2' }
    const other = { ...draft, versionRef: { assetRef: ref, immutableVersionId: 'draft-v3' }, resolvedVersion: 'Selected version' }
    const root = '/api/v1/governance/assets/agent/draft-agent'
    let refreshing = false
    const assetRefresh: { finish?: (response: Response) => void } = {}
    let finishSave: ((response: Response) => void) | undefined
    const posted = vi.fn()
    vi.stubGlobal('fetch', vi.fn(async (input: string, init?: RequestInit) => {
      const { pathname } = new URL(input, 'http://test.invalid')
      if (pathname.endsWith('/capabilities')) {
        return envelope({ registryId: 'synthetic', draftNamespaces: ['demo'], externalAuthorities: [] })
      }
      if (pathname === root) {
        return refreshing ? new Promise<Response>(resolve => { assetRefresh.finish = resolve }) : envelope(editable)
      }
      if (pathname === `${root}/versions` && init?.method === 'POST') {
        posted(init.body)
        return new Promise<Response>(resolve => { finishSave = resolve })
      }
      if (pathname === `${root}/versions`) return envelope({ items: [draft], total: 1, page: 0, size: 20 })
      if (pathname === `${root}/versions/draft-v1`) return envelope(draft)
      if (pathname === `${root}/versions/draft-v2`) return envelope(saved)
      if (pathname === `${root}/versions/draft-v3`) return envelope(other)
      if (pathname.endsWith('/dependencies')) return envelope({ items: [], total: 0 })
      if (pathname.endsWith('/feedback/options')) return envelope([], 403)
      if (pathname.includes('/feedback/versions/')) return envelope({ items: [] })
      throw new Error(`Unexpected path: ${pathname}`)
    }))

    const history = renderAt('/dashboard/assets/agent/draft-agent?versionId=draft-v1')
    const add = await screen.findByRole('group', { name: 'New version draft' })
    const edit = await screen.findByRole('group', { name: 'Edit version draft' })
    fireEvent.change(within(add).getByLabelText('Version label'), { target: { value: 'unsaved-v2' } })
    fireEvent.change(within(edit).getByLabelText('Description'), { target: { value: 'Unsaved edit' } })

    async function reauthorize() {
      refreshing = true
      assetRefresh.finish = undefined
      await act(async () => {
        focusManager.setFocused(false)
        focusManager.setFocused(true)
      })
      await waitFor(() => expect(assetRefresh.finish).toBeDefined())
      expect(screen.queryByLabelText('Version label')).toBeNull()
      refreshing = false
      await act(async () => { assetRefresh.finish?.(envelope(editable)) })
    }

    await reauthorize()
    expect(await screen.findByDisplayValue('unsaved-v2')).toBeTruthy()
    expect(await screen.findByDisplayValue('Unsaved edit')).toBeTruthy()

    const addAfterRefresh = screen.getByRole('group', { name: 'New version draft' })
    fireEvent.change(within(addAfterRefresh).getByLabelText('Description'), { target: { value: 'Draft to save' } })
    fireEvent.click(within(addAfterRefresh).getByRole('button', { name: 'Save draft' }))
    await waitFor(() => expect(posted).toHaveBeenCalledOnce())

    await reauthorize()
    const saving = within(await screen.findByRole('group', { name: 'New version draft' }))
    expect(saving.getByRole('button', { name: /Saving/ }).matches(':disabled')).toBe(true)
    const form = saving.getByRole('button', { name: /Saving/ }).closest('form')
    if (!form) throw new Error('Expected a draft form')
    fireEvent.submit(form)
    expect(posted).toHaveBeenCalledOnce()
    if (switchVersion) {
      await act(async () => history.push('/dashboard/assets/agent/draft-agent?versionId=draft-v3'))
      expect(await screen.findByRole('heading', { name: other.resolvedVersion })).toBeTruthy()
    }
    await act(async () => { finishSave?.(envelope(saved)) })
    expect(await screen.findByRole('heading', { name: expectedHeading })).toBeTruthy()
    await waitFor(() => expect(screen.getByText('Draft saved.')).toBeTruthy())
    expect(new URLSearchParams(history.location.search).get('versionId')).toBe(expectedVersion)
    const savedForm = within(screen.getByRole('group', { name: 'New version draft' }))
    expect(savedForm.getByLabelText('Version label')).toHaveProperty('value', '')
    expect(savedForm.getByLabelText('Description')).toHaveProperty('value', '')
  })

  it('submits an external registration draft and follows its immutable version', async () => {
    const newRef = { registryId: 'synthetic', assetType: 'knowledge', stableId: 'asset-ref' }
    const newVersionRef = { assetRef: newRef, immutableVersionId: 'version-ref' }
    const savedAsset = {
      ...asset, assetRef: newRef, name: 'External guide', sourceMode: 'external',
      authorityId: 'demo-source', externalAssetId: 'guide-1', state: 'draft', nativeLocation: null,
    }
    const savedVersion = {
      ...version, versionRef: newVersionRef, resolvedVersion: 'v1', governanceState: 'draft',
      nativeState: null, sourceSnapshot: { ...version.sourceSnapshot, externalRevision: 'rev-1' }, revision: 1,
    }

    const posted = vi.fn()
    vi.stubGlobal('fetch', vi.fn(async (input: string, init?: RequestInit) => {
      const path = new URL(input, 'http://test.invalid').pathname
      const prefix = '/api/v1/governance/assets'
      if (path === `${prefix}/capabilities`) {
        return envelope({ registryId: 'synthetic', draftNamespaces: ['demo'], externalAuthorities: ['demo-source'] })
      }
      if (path === prefix && init?.method === 'POST') {
        posted(init.body)
        return envelope({ asset: savedAsset, version: savedVersion })
      }
      if (path === `${prefix}/knowledge/asset-ref`) return envelope(savedAsset)
      if (path === `${prefix}/knowledge/asset-ref/versions`) {
        return envelope({ items: [savedVersion], total: 1, page: 0, size: 20 })
      }
      if (path === `${prefix}/knowledge/asset-ref/versions/version-ref`) return envelope(savedVersion)
      throw new Error(`Unexpected path: ${path}`)
    }))
    renderAt('/dashboard/assets/new')

    async function choose(label: string, option: string) {
      fireEvent.keyDown(await screen.findByRole('combobox', { name: label }), { key: 'ArrowDown' })
      fireEvent.keyDown(await screen.findByRole('option', { name: option }), { key: 'Enter' })
      await waitFor(() => expect(screen.queryByRole('listbox')).toBeNull())
    }
    await choose('Source mode', 'External reference')
    await choose('Asset type', 'Knowledge')
    await choose('Namespace', 'demo')
    await choose('Authority', 'demo-source')
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'External guide' } })
    fireEvent.change(screen.getByLabelText('External asset ID'), { target: { value: 'guide-1' } })
    fireEvent.change(screen.getByLabelText('Version label'), { target: { value: 'v1' } })
    fireEvent.change(screen.getByLabelText('External revision ID'), { target: { value: 'rev-1' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
    await waitFor(() => expect(posted).toHaveBeenCalledOnce())
    expect(JSON.parse(posted.mock.calls[0][0])).toMatchObject({
      assetType: 'knowledge', namespace: 'demo', sourceMode: 'external',
      authorityId: 'demo-source', externalAssetId: 'guide-1', version: { resolvedVersion: 'v1', externalRevision: 'rev-1' },
    })
    expect(await screen.findByRole('heading', { name: 'External guide' })).toBeTruthy()
    expect(await screen.findByText('rev-1')).toBeTruthy()
  })

  it('denies a directly entered registration route when no draft namespace is authorized', async () => {
    const request = vi.fn(async (_input: string) => envelope({ registryId: 'synthetic', draftNamespaces: [], externalAuthorities: [] }))
    vi.stubGlobal('fetch', request)

    renderAt('/dashboard/assets/new')
    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access')
    expect(screen.queryByRole('button', { name: 'Save draft' })).toBeNull()
    expect(request.mock.calls.map(([url]) => url)).toContain('/api/v1/governance/assets/capabilities')
    expect(request.mock.calls.map(([url]) => url)).not.toContain('/api/v1/governance/assets')
  })
})

import { queryOptions, useQuery } from '@tanstack/react-query'
import { fetchJson, getCsrfHeaders } from '@/api/client'

export const assetTypes = ['skill', 'suite', 'workflow', 'agent', 'tool', 'contract', 'prompt_rules', 'knowledge'] as const
export const states = ['ungoverned', 'draft', 'pending', 'approved', 'disabled', 'archived'] as const
export const sourceModes = ['native_registry', 'descriptor', 'external'] as const

type AssetType = typeof assetTypes[number]
type State = typeof states[number]
type SourceMode = typeof sourceModes[number]
type Risk = 'low' | 'medium' | 'high'
type Visibility = 'PRIVATE' | 'NAMESPACE_ONLY'
type Health = 'healthy' | 'unavailable' | 'drifted' | 'unverified'

export type AssetRef = { registryId: string; assetType: AssetType; stableId: string }
type VersionRef = { assetRef: AssetRef; immutableVersionId: string }

export type CatalogAsset = {
  assetRef: AssetRef
  namespace: string
  name: string
  businessCategory: string | null
  creatorId: string | null
  maintainerIds: string[]
  ownerId: string | null
  risk: Risk | null
  visibility: Visibility | 'PUBLIC'
  sourceMode: SourceMode
  authorityId: string
  approvedVersionRef: VersionRef | null
  sourceHealth: { state: Health; observedRevision: string | null; checkedAt: string | null }
  state: State
  canDraft: boolean
  nativeLocation: { slug: string; version: string | null } | null
  externalAssetId: string | null
}

export type CatalogVersion = {
  versionRef: VersionRef
  resolvedVersion: string
  governanceState: State
  nativeState: string | null
  sourceSnapshot: {
    externalRevision: string | null
    packageFingerprint: string | null
    complianceSnapshotDigest: string | null
  }
  testEvidenceRefs: string[]
  descriptor: { description: string } | null
  revision: number | null
  createdAt: string
}

export type CatalogCapabilities = { registryId: string; draftNamespaces: string[]; externalAuthorities: string[] }

export type CatalogFilters = Partial<Record<
  'q' | 'assetType' | 'namespace' | 'ownerId' | 'businessCategory' | 'state' | 'sourceMode', string
>>

type Page<T> = { items: T[]; total: number; page: number; size: number }

export type Summary = {
  total: number
  byType: Record<string, number>
  byState: Record<string, number>
  byOwner: Record<string, number>
  ownerUnassigned: number
  pendingDependencies: number | null
}

export type DraftInput = { resolvedVersion: string } & (
  { externalRevision: string; descriptor?: never } | { descriptor: { description: string }; externalRevision?: never }
)

export type RegistrationInput = {
  assetType: string
  namespace: string
  name: string
  businessCategory?: string
  risk: string
  visibility: string
  version: DraftInput
} & (
  { sourceMode: 'external'; authorityId: string; externalAssetId: string } | { sourceMode: 'descriptor' }
)

const root = '/api/v1/governance/assets'
const enc = encodeURIComponent
type AssetPath = { assetType: string; stableId: string }

function assetPath(ref: AssetPath) {
  return `${root}/${enc(ref.assetType)}/${enc(ref.stableId)}`
}

function queryString(fields: Record<string, string | number | undefined>) {
  const params = new URLSearchParams()
  Object.entries(fields).forEach(([key, value]) => {
    if (value !== undefined && value !== '') params.set(key, String(value))
  })
  return params.size ? `?${params}` : ''
}

function read<T>(url: string, signal: AbortSignal) {
  return fetchJson<T>(url, { signal, credentials: 'same-origin', cache: 'no-store', timeoutMs: 10000 })
}

function write<T>(url: string, method: 'POST' | 'PATCH', body: RegistrationInput | DraftInput | {
  expectedRevision: number
  version: DraftInput
}) {
  return fetchJson<T>(url, {
    method,
    credentials: 'same-origin',
    headers: getCsrfHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify(body),
  })
}

export const catalogApi = {
  scope: (actor: string, registry: string) => ['governance', 'assets', actor, registry] as const,
  capabilities: (actor: string, enabled: boolean) => queryOptions({
    queryKey: ['governance', 'assets', actor, 'capabilities'],
    queryFn: ({ signal }) => read<CatalogCapabilities>(`${root}/capabilities`, signal),
    enabled,
    retry: false,
    meta: { skipGlobalErrorHandler: true },
    staleTime: 0,
  }),
  list: (actor: string, registry: string, filters: CatalogFilters, page: number) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'list', filters, page],
    queryFn: ({ signal }) => read<Page<CatalogAsset>>(root + queryString({ ...filters, page }), signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  summary: (actor: string, registry: string, filters: CatalogFilters) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'summary', filters],
    queryFn: ({ signal }) => read<Summary>(`${root}/summary${queryString(filters)}`, signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  asset: (actor: string, registry: string, ref: AssetPath) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'detail', ref],
    queryFn: ({ signal }) => read<CatalogAsset>(assetPath(ref), signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  versions: (actor: string, registry: string, ref: AssetPath, page: number) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'versions', ref, page],
    queryFn: ({ signal }) => read<Page<CatalogVersion>>(`${assetPath(ref)}/versions${queryString({ page })}`, signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  version: (actor: string, registry: string, ref: AssetPath, version: string) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'version', ref, version],
    queryFn: ({ signal }) => read<CatalogVersion>(`${assetPath(ref)}/versions/${enc(version)}`, signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  register: (input: RegistrationInput) => write<{ asset: CatalogAsset; version: CatalogVersion }>(root, 'POST', input),
  addVersion: (ref: AssetPath, input: DraftInput) => write<CatalogVersion>(`${assetPath(ref)}/versions`, 'POST', input),
  editVersion: (ref: VersionRef, version: DraftInput, expectedRevision: number) => write<CatalogVersion>(
    `${assetPath(ref.assetRef)}/versions/${enc(ref.immutableVersionId)}`, 'PATCH', { version, expectedRevision },
  ),
}

export function readCatalogSearch(search: Record<string, unknown>): CatalogFilters & { page: number } {
  const text = (key: string) => {
    const value = search[key]
    return typeof value === 'string' ? value.slice(0, 256) || undefined : undefined
  }
  const page = Number(search.page)
  return {
    q: text('q'),
    assetType: text('assetType'),
    namespace: text('namespace'),
    ownerId: text('ownerId'),
    businessCategory: text('businessCategory'),
    state: text('state'),
    sourceMode: text('sourceMode'),
    page: Number.isInteger(page) && page >= 0 && page <= 2147483647 ? page : 0,
  }
}

export function useCatalogCapabilities(actor: string, enabled: boolean) {
  return useQuery(catalogApi.capabilities(actor, enabled))
}

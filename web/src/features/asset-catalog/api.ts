import { queryOptions, useQuery } from '@tanstack/react-query'
import { fetchJson, getCsrfHeaders } from '@/api/client'
import type { components, operations } from '@/api/generated/schema'

type CatalogSchemas = components['schemas']
export type AssetRef = CatalogSchemas['AssetRef']
type VersionRef = CatalogSchemas['VersionRef']
export type CatalogAsset = CatalogSchemas['Asset']
export type CatalogVersion = CatalogSchemas['Draft']
export type CatalogCapabilities = CatalogSchemas['Capabilities']
export type Summary = CatalogSchemas['Summary']
export type CatalogFilters = Omit<NonNullable<operations['listGovernanceAssets']['parameters']['query']>, 'page' | 'size'>

type RegisterRequest = CatalogSchemas['RegisterRequest']
export const assetTypes = ['skill', 'suite', 'workflow', 'agent', 'tool', 'contract', 'prompt_rules', 'knowledge'] as const satisfies readonly AssetRef['assetType'][]
export const states = ['ungoverned', 'draft', 'pending', 'approved', 'disabled', 'archived'] as const satisfies readonly CatalogAsset['state'][]
export const sourceModes = ['native_registry', 'descriptor', 'external'] as const satisfies readonly CatalogAsset['sourceMode'][]
export const risks = ['low', 'medium', 'high'] as const satisfies readonly RegisterRequest['risk'][]
export const visibilities = ['PRIVATE', 'NAMESPACE_ONLY'] as const satisfies readonly RegisterRequest['visibility'][]

export type DraftInput = Pick<CatalogSchemas['VersionRequest'], 'resolvedVersion' | 'edges'> & (
  { externalRevision: string; descriptor?: never }
  | { descriptor: CatalogSchemas['DescriptorRequest']; externalRevision?: never }
)
export type RegistrationInput = Omit<RegisterRequest, 'version' | 'sourceMode' | 'authorityId' | 'externalAssetId'>
  & { version: DraftInput }
  & (
    { sourceMode: 'external'; authorityId: string; externalAssetId: string }
    | { sourceMode: 'descriptor' }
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

function write<T>(url: string, method: 'POST' | 'PATCH', body: RegistrationInput | DraftInput | CatalogSchemas['SubmitRequest']
  | CatalogSchemas['ReviewRequest'] | {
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

function versionPath(version: VersionRef) {
  return `${assetPath(version.assetRef)}/versions/${enc(version.immutableVersionId)}`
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
    queryFn: ({ signal }) => read<CatalogSchemas['PageAsset']>(root + queryString({ ...filters, page }), signal),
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
    queryFn: ({ signal }) => read<CatalogSchemas['PageDraft']>(`${assetPath(ref)}/versions${queryString({ page })}`, signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  version: (actor: string, registry: string, ref: AssetPath, version: string) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'version', ref, version],
    queryFn: ({ signal }) => read<CatalogVersion>(`${assetPath(ref)}/versions/${enc(version)}`, signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  register: (input: RegistrationInput) => write<CatalogSchemas['DraftResult']>(root, 'POST', input),
  addVersion: (ref: AssetPath, input: DraftInput) => write<CatalogVersion>(`${assetPath(ref)}/versions`, 'POST', input),
  editVersion: (ref: VersionRef, version: DraftInput, expectedRevision: number) => write<CatalogVersion>(
    `${assetPath(ref.assetRef)}/versions/${enc(ref.immutableVersionId)}`, 'PATCH', { version, expectedRevision },
  ),
  relations: (actor: string, registry: string, ref: VersionRef, direction: 'dependencies' | 'impact', depth: number, page: number) =>
    queryOptions({
      queryKey: [...catalogApi.scope(actor, registry), direction, ref, depth, page],
      queryFn: ({ signal }) => read<CatalogSchemas['RelationPage']>(
        `${versionPath(ref)}/${direction}${queryString({ depth, page })}`, signal),
      staleTime: 0,
      refetchOnWindowFocus: 'always',
      retry: false,
      meta: { skipGlobalErrorHandler: true },
    }),
  diff: (actor: string, registry: string, ref: VersionRef, againstVersionId: string) => queryOptions({
    queryKey: [...catalogApi.scope(actor, registry), 'diff', ref, againstVersionId],
    queryFn: ({ signal }) => read<CatalogSchemas['VersionDiff']>(
      `${versionPath(ref)}/diff${queryString({ againstVersionId })}`, signal),
    enabled: Boolean(againstVersionId && ref.immutableVersionId !== againstVersionId),
    staleTime: 0,
    refetchOnWindowFocus: 'always',
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  submit: (ref: VersionRef, expectedRevision: number) =>
    write<CatalogVersion>(`${versionPath(ref)}/submit`, 'POST', { expectedRevision }),
  review: (ref: VersionRef, input: CatalogSchemas['ReviewRequest']) =>
    write<CatalogSchemas['ReviewResult']>(`${versionPath(ref)}/review`, 'POST', input),
}

export function readCatalogSearch(search: Record<string, unknown>): CatalogFilters & { page: number } {
  const text = (key: string) => {
    const value = search[key]
    return typeof value === 'string' ? value.slice(0, 256) || undefined : undefined
  }
  const page = Number(search.page)
  return {
    q: text('q'),
    assetType: assetTypes.find(value => value === search.assetType),
    namespace: text('namespace'),
    ownerId: text('ownerId'),
    businessCategory: text('businessCategory'),
    state: states.find(value => value === search.state),
    sourceMode: sourceModes.find(value => value === search.sourceMode),
    page: Number.isInteger(page) && page >= 0 && page <= 2147483647 ? page : 0,
  }
}

export function useCatalogCapabilities(actor: string, enabled: boolean) {
  return useQuery(catalogApi.capabilities(actor, enabled))
}

import { assetTypes } from '@/features/asset-catalog/api'
import type { AssetRef } from '@/features/asset-catalog/api'

export const runsRoute = '/dashboard/runs'

export const runEvidence = ['self_reported', 'adapter_reported', 'runtime_observed'] as const
export const runStates = [
  'UNKNOWN', 'RUNNING', 'PAUSED', 'INCOMPLETE', 'PENDING_RECONCILIATION',
  'SUCCEEDED', 'FAILED', 'CANCELLED', 'CONFLICT',
] as const
export const identifierPattern = '[A-Za-z0-9][A-Za-z0-9_.~\\-]{0,127}'

export interface RunFilters {
  from?: string
  to?: string
  assetType?: AssetRef['assetType']
  stableId?: string
  immutableVersionId?: string
  sourceId?: string
  evidence?: string
  state?: string
  actorId?: string
}

export interface RunSearch extends RunFilters {
  page?: number
  view?: 'sources'
  detailSourceId?: string
  detailRunId?: string
  manageSourceId?: string
}

export function readRunSearch(search: Record<string, unknown>): RunSearch {
  const assetType = assetTypes.find(type => type === search.assetType)
  const stableId = assetType ? identifier(search.stableId) : undefined
  const detailSourceId = identifier(search.detailSourceId)
  const detailRunId = detailSourceId ? identifier(search.detailRunId) : undefined
  const from = instant(search.from)
  const to = instant(search.to)
  const validPeriod = from && to && Date.parse(from) < Date.parse(to)
  const page = typeof search.page === 'number' || typeof search.page === 'string' ? Number(search.page) : 0

  return {
    view: search.view === 'sources' ? 'sources' : undefined,
    page: Number.isInteger(page) && page >= 0 && page <= 2_147_483_647 ? page : 0,
    from: validPeriod ? from : undefined,
    to: validPeriod ? to : undefined,
    assetType,
    stableId,
    immutableVersionId: stableId ? identifier(search.immutableVersionId) : undefined,
    sourceId: identifier(search.sourceId),
    evidence: runEvidence.find(value => value === search.evidence),
    state: runStates.find(value => value === search.state),
    actorId: identity(search.actorId),
    detailSourceId: detailRunId ? detailSourceId : undefined,
    detailRunId,
    manageSourceId: search.view === 'sources' ? identifier(search.manageSourceId) : undefined,
  }
}

function identifier(value: unknown): string | undefined {
  const text = typeof value === 'number' && Number.isSafeInteger(value) ? String(value) : value
  return typeof text === 'string' && /^[A-Za-z0-9][A-Za-z0-9_.~-]{0,127}$/.test(text) ? text : undefined
}

function identity(value: unknown) {
  return typeof value === 'string' && value.trim() && value.length <= 128 ? value : undefined
}

function instant(value: unknown) {
  if (typeof value !== 'string' || !/^\d{4}-\d\d-\d\dT.*(?:Z|[+-]\d\d:\d\d)$/.test(value)) return
  const time = Date.parse(value)
  return Number.isFinite(time) ? new Date(time).toISOString() : undefined
}

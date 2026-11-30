import { assetTypes } from '@/features/asset-catalog/api'
import type { AssetRef } from '@/features/asset-catalog/api'

export const runsRoute = '/dashboard/runs'

export const runEvidence = ['self_reported', 'adapter_reported', 'runtime_observed'] as const
export const runStates = [
  'unknown', 'running', 'paused', 'incomplete', 'pending_reconciliation',
  'succeeded', 'failed', 'cancelled', 'conflict',
] as const
export const identifierPattern = '[A-Za-z0-9][A-Za-z0-9_.~\\-]{0,127}'
export const catalogIdentifierPattern = '[A-Za-z0-9][A-Za-z0-9._:+\\-]{0,127}'
const catalogIdentifier = new RegExp(`^${catalogIdentifierPattern}$`)
const actorIdentifier = /^[A-Za-z0-9][A-Za-z0-9_.:+@~-]{0,127}$/
const sourceIdentifier = /^[A-Za-z0-9][A-Za-z0-9_.~-]{0,127}$/
const floatingLabels = new Set(['latest', 'head', 'main', 'master', 'stable', 'current', 'default', 'next'])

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

export type RunFilterSearch = { [Field in keyof RunFilters]: string | undefined }

export interface RunSearch extends RunFilterSearch {
  page?: number
  view?: 'sources'
  detailSourceId?: string
  detailRunId?: string
  manageSourceId?: string
}

const filterFields = ['from', 'to', 'assetType', 'stableId', 'immutableVersionId', 'sourceId',
  'evidence', 'state', 'actorId'] as const

export function readRunSearch(search: Record<string, unknown>): RunSearch {
  const detailSourceId = identifier(filterText(search.detailSourceId))
  const detailRunId = detailSourceId ? identifier(filterText(search.detailRunId)) : undefined
  const page = typeof search.page === 'number' || typeof search.page === 'string' ? Number(search.page) : 0
  const filters: RunFilterSearch = {}
  for (const name of filterFields) {
    const value = filterText(search[name])
    if (value !== undefined) filters[name] = value
  }

  return {
    ...filters,
    view: search.view === 'sources' ? 'sources' : undefined,
    page: Number.isInteger(page) && page >= 0 && page <= 2_147_483_647 ? page : 0,
    detailSourceId: detailRunId ? detailSourceId : undefined,
    detailRunId,
    manageSourceId: search.view === 'sources' ? identifier(filterText(search.manageSourceId)) : undefined,
  }
}

export function validateRunFilters(input: RunFilterSearch): RunFilters | undefined {
  const assetType = assetTypes.find(type => type === input.assetType)
  const stableId = assetType ? identifier(input.stableId, catalogIdentifier) : undefined
  const version = stableId ? identifier(input.immutableVersionId, catalogIdentifier) : undefined
  const immutableVersionId = version && !floatingLabels.has(version.toLowerCase()) ? version : undefined
  const from = runSearchInstant(input.from)
  const to = runSearchInstant(input.to)
  if (input.from !== undefined || input.to !== undefined) {
    if (!from || !to) return undefined
    const duration = Date.parse(to) - Date.parse(from)
    const fraction = subMillisecond(to) - subMillisecond(from)
    const limit = 90 * 86_400_000
    if (duration < 0 || (duration === 0 && fraction <= 0)
      || duration > limit || (duration === limit && fraction > 0)) return undefined
  }

  const result: RunFilters = {
    from, to, assetType, stableId, immutableVersionId,
    sourceId: identifier(input.sourceId),
    evidence: runEvidence.find(value => value === input.evidence),
    state: runStates.find(value => value === input.state),
    actorId: identifier(input.actorId, actorIdentifier),
  }
  return filterFields.every(field => input[field] === undefined || result[field] !== undefined) ? result : undefined
}

function filterText(value: unknown): string | undefined {
  if (value === undefined) return undefined
  if (typeof value === 'string') return value
  if (typeof value === 'number' && !Number.isSafeInteger(value)) return JSON.stringify([value])
  return JSON.stringify(value)
}

function identifier(value: string | undefined, pattern = sourceIdentifier) {
  return value !== undefined && pattern.test(value) ? value : undefined
}

export function runSearchInstant(value: string | undefined) {
  if (!value || !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?(?:Z|[+-]\d\d:\d\d)$/.test(value)) return
  const offset = /[+-](\d\d):(\d\d)$/.exec(value)
  if (offset && (Number(offset[1]) > 18 || Number(offset[2]) > 59
    || (offset[1] === '18' && offset[2] !== '00'))) return
  const wall = Date.parse(value.slice(0, 19) + 'Z')
  if (!Number.isFinite(wall) || new Date(wall).toISOString().slice(0, 19) !== value.slice(0, 19)) return
  return Number.isFinite(Date.parse(value)) ? value : undefined
}

function subMillisecond(instant: string) {
  const fraction = /\.(\d{1,9})/.exec(instant)?.[1] ?? ''
  return Number(fraction.padEnd(9, '0').slice(3))
}

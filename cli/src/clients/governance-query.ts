import { z } from 'zod'

const assetType = z.enum(['skill', 'suite', 'workflow', 'agent', 'tool', 'contract', 'prompt_rules', 'knowledge'])
const catalogId = z.string().regex(/^[A-Za-z0-9][A-Za-z0-9._:+-]{0,127}$/)
const floatingVersions = new Set(['latest', 'head', 'main', 'master', 'stable', 'current', 'default', 'next'])

export const governanceVersionOptions = z.strictObject({
  assetType,
  stableId: catalogId.brand<'GovernanceStableId'>(),
  immutableVersionId: catalogId.refine(id => !floatingVersions.has(id.toLowerCase())).brand<'GovernanceVersionId'>()
})

const pagination = {
  page: z.number().int().min(0).max(2_147_483_647).optional(),
  size: z.number().int().min(1).max(100).optional()
}

export const governanceAssetFilters = z.strictObject({
  q: z.string().optional(),
  assetType: assetType.optional(),
  namespace: z.string().optional(),
  ownerId: z.string().optional(),
  businessCategory: z.string().optional(),
  state: z.enum(['ungoverned', 'draft', 'pending', 'approved', 'disabled', 'archived']).optional(),
  sourceMode: z.enum(['native_registry', 'descriptor', 'external']).optional(),
  ...pagination
})

export const governanceRelationOptions = governanceVersionOptions.extend({
  ...pagination,
  depth: z.number().int().min(1).max(5).optional()
})

export const governanceQuerySchema = z.discriminatedUnion('action', [
  governanceAssetFilters.extend({ action: z.literal('assets') }),
  governanceVersionOptions.extend({ action: z.literal('version') }),
  governanceRelationOptions.extend({ action: z.enum(['dependencies', 'impact']) })
])

export type GovernanceQuery = z.infer<typeof governanceQuerySchema>

function withSearchParams(path: string, params: Record<string, string | number | undefined>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined) search.set(key, String(value))
  }
  const encoded = search.toString()
  return encoded ? `${path}?${encoded}` : path
}

export function governanceReadPath(query: GovernanceQuery): string {
  const assets = '/governance/assets'
  if (query.action === 'assets') {
    return withSearchParams(assets, {
      q: query.q,
      assetType: query.assetType,
      namespace: query.namespace,
      ownerId: query.ownerId,
      businessCategory: query.businessCategory,
      state: query.state,
      sourceMode: query.sourceMode,
      page: query.page,
      size: query.size
    })
  }

  const version = `${assets}/${query.assetType}/${encodeURIComponent(query.stableId)}/versions/${encodeURIComponent(query.immutableVersionId)}`
  if (query.action === 'version') return version
  return withSearchParams(`${version}/${query.action}`, { depth: query.depth, page: query.page, size: query.size })
}

import { defaultParseSearch } from '@tanstack/react-router'

const opaqueSearchFields = [
  'stableId', 'immutableVersionId', 'versionId', 'sourceId', 'actorId', 'detailSourceId', 'detailRunId', 'manageSourceId',
] as const

// The router's default JSON parsing can coerce numeric-looking IDs before validation.
export function parseApplicationSearch(search: string): Record<string, unknown> {
  const parsed: Record<string, unknown> = { ...defaultParseSearch(search) }
  const params = new URLSearchParams(search)
  for (const field of opaqueSearchFields) {
    const values = params.getAll(field).map(opaqueValue)
    if (values.length) parsed[field] = values.length === 1 ? values[0] : values
  }
  return parsed
}

function opaqueValue(raw: string): string {
  // The default link serializer adds JSON quotes to strings that would be coerced.
  if (raw.startsWith('"') && raw.endsWith('"')) {
    try {
      const decoded: unknown = JSON.parse(raw)
      if (typeof decoded === 'string') return decoded
    } catch {
      return raw
    }
  }
  return raw
}

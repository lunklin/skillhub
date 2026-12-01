import { fetchJson, getCsrfHeaders } from '@/api/client'

export type GovernanceResponse<Endpoint extends {
  responses: { 200: { content: { '*/*': { data?: unknown } } } }
}> = NonNullable<Endpoint['responses'][200]['content']['*/*']['data']>

export const governanceRoot = '/api/v1/governance'

export function governanceResource(path: string, ...segments: string[]) {
  return [governanceRoot + path, ...segments.map(encodeURIComponent)].join('/')
}

export function governanceQuery(fields: Record<string, string | number | undefined>) {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(fields)) {
    if (value !== undefined && value !== '') params.set(key, String(value))
  }
  return params.size ? `?${params}` : ''
}

export function governanceRead<T>(url: string, signal: AbortSignal) {
  return fetchJson<T>(url, { signal, credentials: 'same-origin', cache: 'no-store', timeoutMs: 10000 })
}

export function governanceWrite<T>(url: string, method: 'PATCH' | 'POST', data?: object) {
  return fetchJson<T>(url, {
    method,
    credentials: 'same-origin',
    cache: 'no-store',
    headers: getCsrfHeaders(data ? { 'Content-Type': 'application/json' } : {}),
    body: data ? JSON.stringify(data) : undefined,
  })
}

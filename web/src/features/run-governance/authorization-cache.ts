import type { Query, QueryCache } from '@tanstack/react-query'
import { ApiError } from '@/shared/lib/api-error'

export function clearDeniedGovernanceData(cache: QueryCache, query: Query<unknown, unknown, unknown>, error: unknown) {
  const key = query.queryKey
  if (key[0] !== 'governance' || !(error instanceof ApiError) || ![401, 403, 404].includes(error.status)) {
    return
  }

  query.setState({ data: undefined })
  // Denial of a Run detail applies to every page of that response and its form options.
  // Denial of the form options alone does not imply that the Run is unreadable.
  if (key[1] !== 'run-read' || key[4] !== 'detail' || typeof key[7] !== 'number') return

  for (const sibling of cache.findAll({ queryKey: key.slice(0, 7) })) {
    if (sibling === query) continue
    if (sibling.getObserversCount() === 0) {
      cache.remove(sibling)
    } else {
      void sibling.cancel({ silent: true })
      sibling.setState({ data: undefined, error, errorUpdatedAt: Date.now(), status: 'error', fetchStatus: 'idle' })
    }
  }
}

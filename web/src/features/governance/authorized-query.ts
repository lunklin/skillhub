import type { QueryObserverSuccessResult, UseQueryResult } from '@tanstack/react-query'

export const authorizedQueryOptions = {
  staleTime: 0,
  refetchOnMount: 'always',
  refetchOnWindowFocus: 'always',
  retry: false,
  meta: { skipGlobalErrorHandler: true },
} as const

export function hasAuthorizedData<T, E>(query: UseQueryResult<T, E>): query is QueryObserverSuccessResult<T, E> {
  return query.isSuccess && query.isFetchedAfterMount && query.fetchStatus === 'idle'
}

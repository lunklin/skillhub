import { queryOptions } from '@tanstack/react-query'
import type { operations } from '@/api/generated/schema'
import { governanceQuery, governanceRead, governanceResource, governanceWrite, type GovernanceResponse } from './api'

export type SourceDetails = GovernanceResponse<operations['getGovernanceSource']>
export type SourceRegistration = operations['registerGovernanceSource']['requestBody']['content']['application/json']
type SourceListing = GovernanceResponse<operations['listGovernanceSources']>
type IssuedCredential = GovernanceResponse<operations['rotateGovernanceSourceCredential']>
type CredentialState = GovernanceResponse<operations['revokeGovernanceSourceCredential']>

const sourcePath = (...ids: string[]) => governanceResource('/sources', ...ids)
const scope = (actor: string, registry: string) => ['governance', 'sources', actor, registry] as const

export const sourceApi = {
  scope,
  list: (actor: string, registry: string, page: number) => queryOptions({
    queryKey: [...scope(actor, registry), 'list', page],
    queryFn: ({ signal }) => governanceRead<SourceListing>(sourcePath() + governanceQuery({ page }), signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  detail: (actor: string, registry: string, sourceId: string) => queryOptions({
    queryKey: [...scope(actor, registry), 'detail', sourceId],
    queryFn: ({ signal }) => governanceRead<SourceDetails>(sourcePath(sourceId), signal),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
  }),
  register: (input: SourceRegistration) => governanceWrite<SourceDetails>(sourcePath(), 'POST', input),
  enable: (sourceId: string, enabled: boolean) => governanceWrite<SourceDetails>(sourcePath(sourceId), 'PATCH', { enabled }),
  rotate: (sourceId: string, expiresAt: string) =>
    governanceWrite<IssuedCredential>(sourcePath(sourceId, 'credentials'), 'POST', { expiresAt }),
  revoke: (sourceId: string, credentialId: string) =>
    governanceWrite<CredentialState>(sourcePath(sourceId, 'credentials', credentialId, 'revoke'), 'POST'),
}

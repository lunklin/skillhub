import { queryOptions } from '@tanstack/react-query'
import type { operations } from '@/api/generated/schema'
import { governanceQuery, governanceRead, governanceResource, governanceWrite, type GovernanceResponse } from './api'
import type { RunFilters } from './search'

export type RunList = GovernanceResponse<operations['listGovernanceRuns']>
export type RunSummary = GovernanceResponse<operations['summarizeGovernanceRuns']>
export type RunDetail = GovernanceResponse<operations['getGovernanceRun']>
export type RunRef = NonNullable<RunDetail['run']>['runRef']
export type RunItem = NonNullable<RunDetail['run']>
export type VersionRef = NonNullable<RunItem['versionRef']>
export type FeedbackPage = GovernanceResponse<operations['listGovernanceVersionFeedback']>
export type FeedbackEntry = NonNullable<FeedbackPage['items']>[number]
export type FeedbackOptions = GovernanceResponse<operations['listGovernanceFeedbackOptions']>
type FeedbackCreate = operations['createGovernanceFeedback']['requestBody']['content']['application/json']
type FeedbackUpdate = operations['updateGovernanceFeedback']['requestBody']['content']['application/json']
export type FeedbackTarget = { runRef: NonNullable<RunRef> } | { versionRef: VersionRef }

const scope = (actor: string, registry: string) => ['governance', 'run-read', actor, registry] as const
const detailScope = (actor: string, registry: string, sourceId: string, runId: string) =>
  [...scope(actor, registry), 'detail', sourceId, runId] as const
const config = {
  staleTime: 0,
  refetchOnWindowFocus: 'always',
  retry: false,
  meta: { skipGlobalErrorHandler: true },
} as const

export const runApi = {
  scope,
  list: (actor: string, registry: string, filters: RunFilters, page: number) => queryOptions({
    ...config,
    queryKey: [...scope(actor, registry), 'list', filters, page],
    queryFn: ({ signal }) => governanceRead<RunList>(governanceResource('/runs') + governanceQuery({ ...filters, page }), signal),
  }),
  summary: (actor: string, registry: string, filters: RunFilters, aggregate = false) => queryOptions({
    ...config,
    queryKey: [...scope(actor, registry), 'summary', filters, aggregate],
    queryFn: ({ signal }) => governanceRead<RunSummary>(governanceResource('/runs', 'summary')
      + governanceQuery({ ...filters, aggregate: aggregate ? 'true' : undefined }), signal),
  }),
  detail: (actor: string, registry: string, sourceId: string, runId: string, feedbackPage: number) => queryOptions({
    ...config,
    refetchOnMount: 'always',
    queryKey: [...detailScope(actor, registry, sourceId, runId), feedbackPage],
    queryFn: ({ signal }) => governanceRead<RunDetail>(
      governanceResource('/runs', sourceId, runId) + governanceQuery({ feedbackPage }), signal),
  }),
  versionFeedback: (actor: string, version: VersionRef, page: number) => queryOptions({
    ...config,
    queryKey: [...scope(actor, version.assetRef.registryId), 'versionFeedback', version, page],
    queryFn: ({ signal }) => governanceRead<FeedbackPage>(governanceResource(
      '/feedback/versions', version.assetRef.assetType, version.assetRef.stableId, version.immutableVersionId,
    ) + governanceQuery({ page }), signal),
  }),
  options: (actor: string, registry: string, target: FeedbackTarget) => queryOptions({
    ...config,
    queryKey: 'runRef' in target
      ? [...detailScope(actor, registry, target.runRef.sourceId ?? '', target.runRef.runId ?? ''), 'options']
      : [...scope(actor, registry), 'options', target],
    queryFn: ({ signal }) => {
      const parameters = 'runRef' in target ? { ...target.runRef } : {
        assetType: target.versionRef.assetRef.assetType,
        stableId: target.versionRef.assetRef.stableId,
        immutableVersionId: target.versionRef.immutableVersionId,
      }
      return governanceRead<FeedbackOptions>(governanceResource('/feedback/options') + governanceQuery(parameters), signal)
    },
  }),
  createFeedback: (input: FeedbackCreate) => governanceWrite<FeedbackEntry>(governanceResource('/feedback'), 'POST', input),
  updateFeedback: (feedbackId: string, input: FeedbackUpdate) =>
    governanceWrite<FeedbackEntry>(governanceResource('/feedback', feedbackId), 'PATCH', input),
}

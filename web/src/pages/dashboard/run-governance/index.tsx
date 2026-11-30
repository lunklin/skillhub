import { getRouteApi, Link } from '@tanstack/react-router'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { runApi } from '@/features/run-governance/run-api'
import { runsRoute, type RunFilters } from '@/features/run-governance/search'
import { DashboardPageHeader } from '@/shared/components/dashboard-page-header'
import { buttonVariants } from '@/shared/ui/button'
import { CatalogSession } from '../asset-catalog/shared'
import { RunDetailPanel } from './detail'
import { RunFilterForm } from './filters'
import { RunListPanel, RunSummaryPanel } from './results'
import { RunRequestError, RunStatusLoading } from './shared'
import { SourcesPanel } from './sources'

const route = getRouteApi(runsRoute)

export function RunGovernancePage() {
  const { t } = useTranslation()
  const { view, page, manageSourceId, detailSourceId, detailRunId, ...filters } = route.useSearch()
  const navigate = route.useNavigate()

  return <div className="min-w-0 space-y-6">
    <DashboardPageHeader title={t('runGovernance.title')} />
    <CatalogSession>{(actor, { registryId }) => <>
      <nav className="flex flex-wrap gap-2" aria-label={t('runGovernance.title')}>
        <Link to={runsRoute} search={{ ...filters, detailSourceId, detailRunId }}
          aria-current={view !== 'sources' ? 'page' : undefined}
          className={buttonVariants({ variant: view === 'sources' ? 'ghost' : 'outline' })}>{t('runGovernance.runs')}</Link>
        <Link to={runsRoute} search={{ ...filters, view: 'sources' }}
          aria-current={view === 'sources' ? 'page' : undefined}
          className={buttonVariants({ variant: view === 'sources' ? 'outline' : 'ghost' })}>{t('runGovernance.sources.title')}</Link>
      </nav>
      {view === 'sources'
        ? <SourcesPanel actor={actor} registry={registryId} page={page ?? 0} sourceId={manageSourceId}
          onPageChange={nextPage => void navigate({ search: { ...filters, view, page: nextPage } })} />
        : detailSourceId && detailRunId
          ? <RunDetailPanel key={JSON.stringify([detailSourceId, detailRunId])}
            actor={actor} registry={registryId} sourceId={detailSourceId} runId={detailRunId} search={{ ...filters, page }} />
          : <RunOverview actor={actor} registry={registryId} filters={filters} page={page ?? 0}
            onApply={next => void navigate({ search: { ...next, page: 0 } })}
            onPage={next => void navigate({ search: { ...filters, page: next } })} />}
    </>}</CatalogSession>
  </div>
}

function RunOverview({ actor, registry, filters, page, onApply, onPage }: {
  actor: string; registry: string; filters: RunFilters; page: number
  onApply: (filters: RunFilters) => void; onPage: (page: number) => void
}) {
  const overview = useQuery(runApi.summary(actor, registry, {}))
  const hasDetail = overview.data?.disclosure === 'detail'
  const filtered = Object.values(filters).some(value => value !== undefined)
  const summary = useQuery({ ...runApi.summary(actor, registry, filters), enabled: hasDetail && filtered })
  if (overview.isPending) return <RunStatusLoading />
  if (overview.isError) return <RunRequestError error={overview.error} retry={() => void overview.refetch()} />
  if (!hasDetail) return <RunSummaryPanel summary={overview.data} />

  return <>
    <RunFilterForm key={JSON.stringify(filters)} filters={filters} onApply={onApply} />
    {!filtered && <RunSummaryPanel summary={overview.data} />}
    {filtered && summary.isPending && <RunStatusLoading />}
    {filtered && summary.isError && <RunRequestError error={summary.error} retry={() => void summary.refetch()} />}
    {filtered && summary.isSuccess && <RunSummaryPanel summary={summary.data} />}
    <RunListPanel actor={actor} registry={registry} filters={filters} page={page} onPage={onPage} />
  </>
}

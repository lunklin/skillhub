import { getRouteApi, Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { runsRoute } from '@/features/run-governance/search'
import { DashboardPageHeader } from '@/shared/components/dashboard-page-header'
import { buttonVariants } from '@/shared/ui/button'
import { CatalogSession } from '../asset-catalog/shared'
import { RunFilterForm } from './filters'
import { SourcesPanel } from './sources'

const route = getRouteApi(runsRoute)

export function RunGovernancePage() {
  const { t } = useTranslation()
  const { view, page, manageSourceId, detailSourceId, detailRunId, ...filters } = route.useSearch()
  const navigate = route.useNavigate()
  const filterKey = JSON.stringify(filters)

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
        : <RunFilterForm key={filterKey} filters={filters} onApply={next => void navigate({ search: { ...next, page: 0 } })} />}
    </>}</CatalogSession>
  </div>
}

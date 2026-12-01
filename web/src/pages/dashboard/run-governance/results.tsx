import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { useQuery } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { runApi, type RunSummary, type VersionRef } from '@/features/run-governance/run-api'
import { runsRoute, type RunFilters, type RunSearch } from '@/features/run-governance/search'
import { formatRunTime, governanceTimeZone } from '@/features/run-governance/time'
import { Pagination } from '@/shared/components/pagination'
import { Button } from '@/shared/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { assetRoute, catalogSection, sectionTitle, textLink } from '../asset-catalog/shared'
import { RunRequestError, RunStatusLoading } from './shared'

export function FixedVersionLink({ version, label }: { version: VersionRef; label?: string }) {
  const { assetRef, immutableVersionId } = version
  return <Link to={assetRoute} params={assetRef} search={{ versionId: immutableVersionId }} className={textLink}>
    {label ?? `${assetRef.assetType}/${assetRef.stableId}@${immutableVersionId}`}
  </Link>
}

export function RunSummaryPanel({ summary, monthly = false }: { summary: RunSummary; monthly?: boolean }) {
  const { t, i18n } = useTranslation()
  const percent = new Intl.NumberFormat(i18n.resolvedLanguage, { style: 'percent', maximumFractionDigits: 1 })
  const number = new Intl.NumberFormat(i18n.resolvedLanguage)
  const formatCount = (count?: number | null) => count == null ? t('runGovernance.na') : number.format(count)
  const states = Object.entries(summary.byState ?? {})
  const evidence = Object.entries(summary.byEvidence ?? {})
  const actors = summary.activeActors
  const coverage = summary.coverage
  const sources = Object.entries(summary.bySource ?? {})
  const title = t(monthly ? 'runGovernance.summary.monthlyAggregate' : 'runGovernance.summary.title')
  return <section className={`${catalogSection} space-y-4`} aria-label={title}>
    <h2 className={sectionTitle}>{title}</h2>
    {summary.from && summary.to && <p className="text-sm text-muted-foreground">
      {t('runGovernance.summary.period', { from: formatRunTime(summary.from, i18n.resolvedLanguage), to: formatRunTime(summary.to, i18n.resolvedLanguage), zone: governanceTimeZone })}
    </p>}
    {summary.disclosure === 'suppressed' ? <p role="status" className="text-sm">{t('runGovernance.summary.suppressed')}</p>
      : <>
        <dl className="grid grid-cols-2 gap-4 sm:grid-cols-3 xl:grid-cols-5">
          <RunFact label={t('runGovernance.summary.workCount')} value={formatCount(summary.workCount)} />
          <RunFact label={t('runGovernance.summary.assetRunCount')} value={formatCount(summary.assetRunCount)} />
          <RunFact label={t('runGovernance.summary.runCount')} value={formatCount(summary.runCount)} />
          <RunFact label={t('runGovernance.summary.successRate')}
            value={summary.successRate == null ? t('runGovernance.na') : percent.format(summary.successRate)} />
          <RunFact label={t('runGovernance.summary.successDenominator')} value={formatCount(summary.successDenominator)} />
        </dl>
        <div className="grid gap-4 border-t pt-4 lg:grid-cols-2">
          {states.length > 0 && <div className="space-y-2">
            <h3 className="text-sm font-semibold">{t('runGovernance.fields.state')}</h3>
            <dl className="grid grid-cols-2 gap-x-3 gap-y-2 xl:grid-cols-3">
              {states.map(([key, count]) => <RunFact key={key}
                label={t(`runGovernance.state.${key}`, { defaultValue: key })} value={formatCount(count)} />)}
            </dl>
          </div>}
          <div className="space-y-2">
            <h3 className="text-sm font-semibold">{t('runGovernance.fields.evidence')}</h3>
            <dl className="grid grid-cols-2 gap-x-3 gap-y-2 xl:grid-cols-3">
              {evidence.map(([key, count]) => <RunFact key={key}
                label={t(`runGovernance.evidence.${key}`, { defaultValue: key })} value={formatCount(count)} />)}
              {actors && <>
                <RunFact label={t('runGovernance.summary.people')} value={formatCount(actors.people)} />
                <RunFact label={t('runGovernance.summary.services')} value={formatCount(actors.services)} />
                <RunFact label={t('runGovernance.summary.unknownRuns')} value={formatCount(actors.unknownRuns)} />
              </>}
            </dl>
          </div>
        </div>
        {coverage && <dl className="grid grid-cols-2 gap-4 border-t pt-4 sm:grid-cols-4">
          <RunFact label={t('runGovernance.sources.connection')} value={t(`runGovernance.summary.${coverage.sourceStatus ?? 'unknown'}`)} />
          <RunFact label={t('runGovernance.sources.coverage')} value={coverage.coverageRate == null ? t('runGovernance.unknown') : percent.format(coverage.coverageRate)} />
          <RunFact label={t('runGovernance.summary.downloads')} value={formatCount(coverage.downloads)} />
          <RunFact label={t('runGovernance.summary.installs')} value={formatCount(coverage.installs)} />
        </dl>}
        {sources.length > 0 && <details className="border-t pt-3 text-sm">
          <summary className="cursor-pointer font-medium">{t('runGovernance.summary.bySource')}</summary>
          <dl className="mt-2 grid grid-cols-2 gap-3 sm:grid-cols-3">
            {sources.map(([source, count]) => <RunFact key={source} label={source} value={formatCount(count)} />)}
          </dl>
        </details>}
        {!!summary.byVersion?.length && <details className="border-t pt-3 text-sm">
          <summary className="cursor-pointer font-medium">{t('runGovernance.summary.byVersion')}</summary>
          <ul className="mt-2 grid gap-2">{summary.byVersion.map(item => item.versionRef && <li key={JSON.stringify(item.versionRef)}
            className="flex flex-wrap items-baseline gap-2">
            <FixedVersionLink version={item.versionRef} />
            <span className="tabular-nums text-muted-foreground">{formatCount(item.count)}</span>
          </li>)}</ul>
        </details>}
      </>}
  </section>
}

export function RunFact({ label, value }: { label: string; value: React.ReactNode }) {
  return <div className="min-w-0 text-sm">
    <dt className="text-muted-foreground">{label}</dt>
    <dd className="mt-0.5 break-words font-medium tabular-nums">{value}</dd>
  </div>
}

export function RunListPanel({ actor, registry, filters, page, onPage }: {
  actor: string; registry: string; filters: RunFilters; page: number; onPage: (page: number) => void
}) {
  const { t, i18n } = useTranslation()
  const query = useQuery(runApi.list(actor, registry, filters, page))
  if (query.isError) return <RunRequestError error={query.error} retry={() => void query.refetch()} />

  if (!hasAuthorizedData(query)) return <RunStatusLoading />
  const { items = [], total = 0, size = 20 } = query.data
  return <section className={`${catalogSection} space-y-3`} aria-label={t('runGovernance.runs')}>
    <h2 className={sectionTitle}>{t('runGovernance.runs')}</h2>
    <p className="text-sm text-muted-foreground" role="status">{t('runGovernance.list.count', { count: total })}</p>
    {items.length === 0 ? <p className="text-sm text-muted-foreground">{t('runGovernance.list.empty')}</p> : <Table>
      <TableHeader><TableRow>
        <TableHead scope="col">{t('runGovernance.fields.run')}</TableHead>
        <TableHead scope="col">{t('runGovernance.fields.version')}</TableHead>
        <TableHead scope="col">{t('runGovernance.fields.state')}</TableHead>
        <TableHead scope="col">{t('runGovernance.fields.evidence')}</TableHead>
        <TableHead scope="col">{t('runGovernance.fields.started', { zone: governanceTimeZone })}</TableHead>
      </TableRow></TableHeader>
      <TableBody>{items.map(run => run.runRef && <TableRow key={JSON.stringify(run.runRef)}>
        <TableCell><RunDetailLink filterSearch={{ ...filters, page }} sourceId={run.runRef.sourceId} runId={run.runRef.runId} />
          <p className="text-xs text-muted-foreground">{run.runRef.sourceId}</p>
        </TableCell>
        <TableCell>{run.versionRef ? <FixedVersionLink version={run.versionRef} label={run.resolvedVersion} /> : t('runGovernance.na')}</TableCell>
        <TableCell>{t(`runGovernance.state.${run.state ?? 'unknown'}`)}</TableCell>
        <TableCell>{run.evidence ? t(`runGovernance.evidence.${run.evidence}`) : t('runGovernance.unknown')}</TableCell>
        <TableCell className="tabular-nums">{run.startedAt ? formatRunTime(run.startedAt, i18n.resolvedLanguage) : t('runGovernance.na')}</TableCell>
      </TableRow>)}</TableBody>
    </Table>}
    {total > size && items.length > 0 && <Pagination page={page} totalPages={Math.ceil(total / size)}
      onPageChange={onPage} mobileCompact />}
    {page > 0 && items.length === 0 && <Button type="button" variant="outline" size="sm"
      onClick={() => onPage(0)}>{t('assetCatalog.firstPage')}</Button>}
  </section>
}

export function RunDetailLink({ sourceId, runId, filterSearch }: {
  sourceId?: string; runId?: string; filterSearch: RunSearch
}) {
  if (!sourceId || !runId) return null
  return <Link to={runsRoute} className={textLink} search={{ ...filterSearch, detailSourceId: sourceId, detailRunId: runId }}>
    {runId}
  </Link>
}

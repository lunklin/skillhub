import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { runApi } from '@/features/run-governance/run-api'
import { runsRoute, type RunSearch } from '@/features/run-governance/search'
import { formatRunTime, governanceTimeZone } from '@/features/run-governance/time'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { catalogSection, sectionTitle, textLink } from '../asset-catalog/shared'
import { FeedbackPanel } from './feedback'
import { FixedVersionLink, RunDetailLink, RunFact } from './results'
import { RunRequestError, RunStatusLoading } from './shared'

export function RunDetailPanel({ actor, registry, sourceId, runId, search }: {
  actor: string; registry: string; sourceId: string; runId: string; search: RunSearch
}) {
  const { t, i18n } = useTranslation()
  const [feedbackPage, setFeedbackPage] = useState(0)
  const query = useQuery(runApi.detail(actor, registry, sourceId, runId, feedbackPage))
  const detail = hasAuthorizedData(query) ? query.data : undefined
  const run = detail?.run
  const events = detail?.timeline ?? []
  const actorLabel = run?.actor?.kind ? t(`runGovernance.actors.${run.actor.kind}`, { defaultValue: t('runGovernance.unknown') }) : undefined

  return <div className="min-w-0 space-y-4">
    <section className={`${catalogSection} space-y-4`}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className={`${sectionTitle} break-all`}>{t('runGovernance.detail.title', { runId })}</h2>
        <Link to={runsRoute} search={search} className={textLink}>{t('runGovernance.closeDetail')}</Link>
      </div>
      {(query.isPending || query.fetchStatus !== 'idle') && <RunStatusLoading />}
      {query.isError && <RunRequestError error={query.error} retry={() => void query.refetch()} />}
      {run && <>
        <dl className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          <RunFact label={t('runGovernance.sources.id')} value={sourceId} />
          {run.versionRef && <RunFact label={t('runGovernance.fields.version')}
            value={<FixedVersionLink version={run.versionRef} label={`${run.resolvedVersion} · ${run.versionRef.immutableVersionId}`} />} />}
          <RunFact label={t('runGovernance.fields.state')} value={t(`runGovernance.state.${run.state ?? 'unknown'}`)} />
          <RunFact label={t('runGovernance.fields.started', { zone: governanceTimeZone })} value={run.startedAt ? formatRunTime(run.startedAt, i18n.resolvedLanguage) : t('runGovernance.na')} />
          <RunFact label={t('runGovernance.fields.received', { zone: governanceTimeZone })} value={run.firstReceivedAt ? formatRunTime(run.firstReceivedAt, i18n.resolvedLanguage) : t('runGovernance.na')} />
          <RunFact label={t('runGovernance.fields.actor')} value={run.actor?.id ? `${actorLabel} · ${run.actor.id}` : actorLabel ?? t('runGovernance.unknown')} />
          {run.root && <RunFact label={t('runGovernance.detail.root')}
            value={<RunDetailLink sourceId={run.root.sourceId} runId={run.root.runId} filterSearch={search} />} />}
          {run.parent && <RunFact label={t('runGovernance.detail.parent')}
            value={<RunDetailLink sourceId={run.parent.sourceId} runId={run.parent.runId} filterSearch={search} />} />}
        </dl>
        <h3 className="text-sm font-semibold">{t('runGovernance.detail.timeline')}</h3>
        {events.length === 0 ? <p className="text-sm text-muted-foreground">{t('runGovernance.detail.noEvents')}</p> : <Table>
          <TableHeader><TableRow>
            <TableHead scope="col">{t('runGovernance.detail.event')}</TableHead>
            <TableHead scope="col">{t('runGovernance.detail.occurred', { zone: governanceTimeZone })}</TableHead>
            <TableHead scope="col">{t('runGovernance.fields.evidence')}</TableHead>
            <TableHead scope="col">{t('runGovernance.detail.errorCategory')}</TableHead>
            <TableHead scope="col">{t('runGovernance.detail.duration')}</TableHead>
          </TableRow></TableHeader>
          <TableBody>{events.map(event => <TableRow key={event.sequence}>
            <TableCell>{event.eventType ? t(`runGovernance.events.${event.eventType}`) : t('runGovernance.unknown')}</TableCell>
            <TableCell className="tabular-nums">{event.occurredAt ? formatRunTime(event.occurredAt, i18n.resolvedLanguage) : t('runGovernance.na')}</TableCell>
            <TableCell>{event.evidence ? t(`runGovernance.evidence.${event.evidence}`) : t('runGovernance.unknown')}</TableCell>
            <TableCell>{event.errorCategory ? t(`runGovernance.errorCategory.${event.errorCategory}`) : t('runGovernance.na')}</TableCell>
            <TableCell className="tabular-nums">{event.durationMs != null ? t('runGovernance.detail.milliseconds', { duration: event.durationMs }) : t('runGovernance.na')}</TableCell>
          </TableRow>)}</TableBody>
        </Table>}
      </>}
    </section>
    {run && <FeedbackPanel actor={actor} registry={registry} target={{ runRef: { sourceId, runId } }}
      page={detail?.feedback} onPage={setFeedbackPage} />}
  </div>
}

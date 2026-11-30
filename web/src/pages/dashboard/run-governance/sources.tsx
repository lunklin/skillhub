import { useId, useState, type FormEvent } from 'react'
import { Link } from '@tanstack/react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { assetTypes } from '@/features/asset-catalog/api'
import { sourceApi, type SourceDetails, type SourceRegistration } from '@/features/run-governance/source-api'
import { identifierPattern, runEvidence, runsRoute } from '@/features/run-governance/search'
import { CopyButton } from '@/shared/components/copy-button'
import { Pagination } from '@/shared/components/pagination'
import { Button } from '@/shared/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { assetRoute, CatalogSelect, catalogSection, sectionTitle, textLink } from '../asset-catalog/shared'
import { RunField, RunRequestError, RunStatusLoading, formText, utcInstant } from './shared'

const manageSearch = { view: 'sources' } as const
const classifications = ['L0', 'L1'] as const

export function SourcesPanel({ actor, registry, page, sourceId, onPageChange }: {
  actor: string; registry: string; page: number; sourceId?: string; onPageChange: (page: number) => void
}) {
  const { t } = useTranslation()
  const list = useQuery(sourceApi.list(actor, registry, page))
  if (list.isPending) return <RunStatusLoading />
  if (list.isError) return <RunRequestError error={list.error} retry={() => void list.refetch()} />
  const { items, total, size } = list.data

  return <div className="space-y-6">
    <section className={catalogSection} aria-label={t('runGovernance.sources.title')}>
      <h2 className={sectionTitle}>{t('runGovernance.sources.title')}</h2>
      {items.length === 0 ? <p className="mt-3 text-sm text-muted-foreground">{t('runGovernance.sources.empty')}</p> : (
        <Table className="mt-2">
          <TableHeader><TableRow>
            <TableHead>{t('runGovernance.sources.id')}</TableHead>
            <TableHead>{t('assetCatalog.fields.namespace')}</TableHead>
            <TableHead>{t('runGovernance.sources.classification')}</TableHead>
            <TableHead>{t('runGovernance.sources.intake')}</TableHead>
          </TableRow></TableHeader>
          <TableBody>{items.map(item => <TableRow key={item.sourceId}>
            <TableCell><Link className={textLink} to={runsRoute}
              search={{ ...manageSearch, page, manageSourceId: item.sourceId }}
              aria-current={sourceId === item.sourceId ? 'true' : undefined}>{item.sourceId}</Link></TableCell>
            <TableCell>{item.namespace}</TableCell>
            <TableCell>{item.classification}</TableCell>
            <TableCell>{t(`runGovernance.sources.${item.intakeEnabled ? 'enabled' : 'disabled'}`)}</TableCell>
          </TableRow>)}</TableBody>
        </Table>
      )}
      {total > size && items.length > 0 && <Pagination page={page} totalPages={Math.ceil(total / size)} onPageChange={onPageChange} mobileCompact />}
      {page > 0 && items.length === 0 && <Button type="button" variant="outline" size="sm" className="mt-3"
        onClick={() => onPageChange(0)}>{t('assetCatalog.firstPage')}</Button>}
    </section>
    {sourceId && <SourceDetailsPanel key={sourceId} actor={actor} registry={registry} sourceId={sourceId} page={page} />}
    <SourceRegistrationForm actor={actor} registry={registry} />
  </div>
}

function SourceRegistrationForm({ actor, registry }: { actor: string; registry: string }) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const registrationForm = useId()
  const [classification, setClassification] = useState<SourceRegistration['classification']>('L0')
  const [evidence, setEvidence] = useState<SourceRegistration['maxEvidence']>('self_reported')
  const [assetType, setAssetType] = useState('')
  const [versions, setVersions] = useState<SourceRegistration['versions']>([])
  const [duplicateVersion, setDuplicateVersion] = useState(false)
  const mutation = useMutation({
    mutationFn: sourceApi.register,
    meta: { skipGlobalErrorHandler: true },
    onSuccess: () => client.invalidateQueries({ queryKey: sourceApi.scope(actor, registry) }),
  })

  function addVersion(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const type = assetTypes.find(value => value === assetType)
    const stableId = formText(form, 'stableId')
    const immutableVersionId = formText(form, 'immutableVersionId')
    if (!type || versions.length >= 64) return
    if (versions.some(item => item.assetRef.assetType === type && item.assetRef.stableId === stableId
      && item.immutableVersionId === immutableVersionId)) {
      setDuplicateVersion(true)
      return
    }
    setDuplicateVersion(false)
    setVersions([...versions, { assetRef: { registryId: registry, assetType: type, stableId }, immutableVersionId }])
    event.currentTarget.reset()
  }

  function register(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!versions.length) return
    const form = new FormData(event.currentTarget)
    mutation.mutate({
      sourceId: formText(form, 'sourceId'),
      namespace: formText(form, 'namespace'),
      supportsPause: form.has('supportsPause'),
      classification,
      maxEvidence: evidence,
      versions,
    })
  }

  return <section className={catalogSection}>
    <h2 className={sectionTitle}>{t('runGovernance.sources.register')}</h2>
    <form id={registrationForm} className="mt-4 grid gap-4" onSubmit={register}>
      <div className="grid gap-4 sm:grid-cols-2">
        <RunField label={t('runGovernance.sources.id')} name="sourceId" required pattern={identifierPattern} />
        <RunField label={t('assetCatalog.fields.namespace')} name="namespace" required pattern={identifierPattern} />
        <CatalogSelect label={t('runGovernance.sources.classification')} value={classification}
          onChange={value => setClassification(classifications.find(item => item === value) ?? 'L0')}
          options={classifications.map(value => ({ value, label: value }))} />
        <CatalogSelect label={t('runGovernance.sources.maxEvidence')} value={evidence}
          onChange={value => setEvidence(runEvidence.find(item => item === value) ?? 'self_reported')}
          options={runEvidence.map(value => ({ value, label: t(`runGovernance.evidence.${value}`) }))} />
      </div>
      <label className="flex items-center gap-2 text-sm">
        <input name="supportsPause" type="checkbox" className="size-4" />{t('runGovernance.sources.supportsPause')}
      </label>
    </form>
    <div className="mt-4 grid gap-2">
        <p className="text-sm font-medium">{t('runGovernance.sources.allowedVersions')}</p>
        {versions.length === 0 && <p className="text-sm text-muted-foreground">{t('runGovernance.sources.versionRequired')}</p>}
        {versions.length > 0 && <ul className="grid gap-2">
          {versions.map((item, index) => <li key={JSON.stringify(item)} className="flex flex-wrap items-center gap-2 text-sm">
            <span className="break-all font-mono">{item.assetRef.assetType}/{item.assetRef.stableId}@{item.immutableVersionId}</span>
            <Button type="button" size="sm" variant="ghost" onClick={() => setVersions(versions.filter((_, row) => row !== index))}>
              {t('runGovernance.sources.removeVersion')}
            </Button>
          </li>)}
        </ul>}
    </div>
    <form className="mt-4 grid gap-4 border-t pt-4 sm:grid-cols-3" onSubmit={addVersion}>
      <CatalogSelect label={t('assetCatalog.fields.assetType')} value={assetType} onChange={setAssetType} required
        options={assetTypes.map(value => ({ value, label: t(`assetCatalog.assetType.${value}`) }))} />
      <RunField label={t('runGovernance.fields.stableId')} name="stableId" required pattern={identifierPattern} />
      <RunField label={t('runGovernance.fields.version')} name="immutableVersionId" required pattern={identifierPattern} />
      <div><Button type="submit" size="sm" variant="outline" disabled={versions.length >= 64}>{t('runGovernance.sources.addVersion')}</Button></div>
      {duplicateVersion && <p role="alert" className="text-sm text-destructive">{t('runGovernance.sources.duplicateVersion')}</p>}
    </form>
    <div className="mt-4 space-y-2">
      <Button form={registrationForm} type="submit" disabled={mutation.isPending || !versions.length}>
        {t('runGovernance.sources.register')}
      </Button>
      {mutation.isError && <RunRequestError error={mutation.error} />}
      {mutation.isSuccess && <p role="status" className="text-sm">{t('runGovernance.sources.registered')}</p>}
    </div>
  </section>
}

function SourceDetailsPanel({ actor, registry, sourceId, page }: {
  actor: string; registry: string; sourceId: string; page: number
}) {
  const { t } = useTranslation()
  const query = useQuery(sourceApi.detail(actor, registry, sourceId))
  return <section className={catalogSection}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className={`${sectionTitle} break-all`}>{sourceId}</h2>
      <Link className={textLink} to={runsRoute} search={{ ...manageSearch, page }}>{t('runGovernance.closeDetail')}</Link>
    </div>
    {query.isPending && <RunStatusLoading />}
    {query.isError && <RunRequestError error={query.error} retry={() => void query.refetch()} />}
    {query.isSuccess && <SourceActions actor={actor} registry={registry} detail={query.data} />}
  </section>
}

function SourceActions({ actor, registry, detail }: { actor: string; registry: string; detail: SourceDetails }) {
  const { t, i18n } = useTranslation()
  const client = useQueryClient()
  const [issuedToken, setIssuedToken] = useState<string>()
  const { source, credential, health } = detail
  const state = credential?.revokedAt ? 'revoked' : credential && Date.parse(credential.expiresAt) <= Date.now() ? 'expired' : 'active'
  const percent = new Intl.NumberFormat(i18n.resolvedLanguage, { style: 'percent', maximumFractionDigits: 1 })
  const command = useMutation({
    mutationFn: async (action: { kind: 'enable'; enabled: boolean } | { kind: 'rotate'; expiresAt: string } | { kind: 'revoke'; id: string }) => {
      setIssuedToken(undefined)
      switch (action.kind) {
        case 'enable': await sourceApi.enable(source.sourceId, action.enabled); break
        case 'revoke': await sourceApi.revoke(source.sourceId, action.id); break
        case 'rotate': {
          const issued = await sourceApi.rotate(source.sourceId, action.expiresAt)
          setIssuedToken(issued.token)
          break
        }
      }
    },
    meta: { skipGlobalErrorHandler: true },
    onSuccess: () => client.invalidateQueries({ queryKey: sourceApi.scope(actor, registry) }),
  })

  function rotate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const expiresAt = utcInstant(formText(new FormData(event.currentTarget), 'expiry'))
    if (!expiresAt) return
    command.mutate({ kind: 'rotate', expiresAt })
  }

  return <div className="mt-3 space-y-4">
    <dl className="grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-3">
      <SourceFact label={t('runGovernance.sources.connection')} value={t(`runGovernance.sources.connectionStates.${detail.connectionState}`)} />
      <SourceFact label={t('runGovernance.sources.accepted')} value={health.accepted ?? 0} />
      <SourceFact label={t('runGovernance.sources.replayed')} value={health.replayed ?? 0} />
      <SourceFact label={t('runGovernance.sources.lastReceived')} value={health.lastReceivedAt ?? t('runGovernance.na')} />
      <SourceFact label={t('runGovernance.sources.pending')} value={health.pendingReconciliation ?? 0} />
      <SourceFact label={t('runGovernance.sources.conflicts')} value={health.terminalConflicts ?? 0} />
      <SourceFact label={t('runGovernance.sources.incomplete')} value={health.incomplete ?? 0} />
      <SourceFact label={t('runGovernance.sources.coverage')}
        value={detail.coverageRate == null ? t('runGovernance.unknown') : percent.format(detail.coverageRate)} />
      <SourceFact label={t('runGovernance.sources.queue')} value={detail.clientQueueDepth ?? t('runGovernance.unknown')} />
      <SourceFact label={t('runGovernance.sources.credential')}
        value={credential ? `${t(`runGovernance.sources.${state}`)} · ${credential.expiresAt}` : t('runGovernance.na')} />
      {Object.entries(health.rejectedByReason ?? {}).map(([reason, count]) =>
        <SourceFact key={reason} label={t('runGovernance.sources.rejected', { reason })} value={count} />)}
    </dl>
    <div className="grid gap-2 text-sm">
      <p className="font-medium">{t('runGovernance.sources.allowedVersions')}</p>
      <ul className="grid gap-1">{source.versions.map(version => <li key={JSON.stringify(version)}>
        <Link to={assetRoute} params={version.assetRef} search={{ versionId: version.immutableVersionId }} className={textLink}>
          {version.assetRef.assetType}/{version.assetRef.stableId}@{version.immutableVersionId}
        </Link>
      </li>)}</ul>
    </div>
    {source.classification === 'L1' && <div className="flex flex-wrap items-end gap-3">
      <Button type="button" variant="outline" disabled={command.isPending}
        onClick={() => command.mutate({ kind: 'enable', enabled: !source.enabled })}>
        {t(`runGovernance.sources.${source.enabled ? 'disable' : 'enable'}`)}
      </Button>
      <form className="flex flex-wrap items-end gap-2" onSubmit={rotate}>
        <RunField type="datetime-local" name="expiry" required label={t('runGovernance.sources.expiry')} />
        <Button type="submit" disabled={command.isPending}>{t(`runGovernance.sources.${credential ? 'rotate' : 'issue'}`)}</Button>
      </form>
      {credential && !credential.revokedAt && <Button type="button" variant="outline" disabled={command.isPending}
        onClick={() => command.mutate({ kind: 'revoke', id: credential.credentialId })}>{t('runGovernance.sources.revoke')}</Button>}
    </div>}
    {command.isError && <RunRequestError error={command.error} />}
    {command.isSuccess && command.variables.kind === 'revoke' &&
      <p role="status" className="text-sm">{t('runGovernance.sources.revocationConfirmed')}</p>}
    {issuedToken && <div className="grid gap-2 rounded-md border p-3" role="status">
      <p className="text-sm font-medium">{t('runGovernance.sources.oneTime')}</p>
      <code className="break-all text-sm">{issuedToken}</code>
      <div className="flex flex-wrap gap-2">
        <CopyButton text={issuedToken} />
        <Button type="button" size="sm" variant="ghost" onClick={() => setIssuedToken(undefined)}>{t('runGovernance.closeDetail')}</Button>
      </div>
    </div>}
  </div>
}

function SourceFact({ label, value }: { label: string; value: string | number }) {
  return <div className="min-w-0">
    <dt className="text-muted-foreground">{label}</dt>
    <dd className="break-words font-medium tabular-nums">{value}</dd>
  </div>
}

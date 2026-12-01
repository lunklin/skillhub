import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { useState, type FormEvent } from 'react'
import { useIsMutating, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import type { components } from '@/api/generated/schema'
import { catalogApi, type CatalogAsset, type CatalogVersion } from '@/features/asset-catalog/api'
import { Pagination } from '@/shared/components/pagination'
import { Button } from '@/shared/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { RunField } from '../run-governance/shared'
import { field, opaqueIdPattern } from './draft-fields'
import { assetRoute, CatalogError, CatalogLoading, CatalogSelect, catalogSection, sectionTitle, textLink } from './shared'

type Schema = components['schemas']
type Lens = 'dependencies' | 'impact'
const decisions = {
  draft: [], ungoverned: [], pending: ['approve', 'return'], approved: ['disable'], disabled: ['archive'], archived: [],
} as const satisfies Record<CatalogVersion['governanceState'], readonly Schema['ReviewRequest']['decision'][]>

interface VersionContext { actor: string; registry: string; version: CatalogVersion }

export function VersionGovernance({ actor, registry, asset, version }: VersionContext & { asset?: CatalogAsset }) {
  const baseline = asset?.approvedVersionRef?.immutableVersionId
  return <>
    <VersionDefinition version={version} />
    <RelationPanel actor={actor} registry={registry} version={version} />
    <VersionComparison actor={actor} registry={registry} version={version} baseline={baseline} />
    {asset && <VersionReview key={version.revision} actor={actor} registry={registry} asset={asset} version={version} />}
  </>
}

function ExactVersion({ version, label }: { version: Schema['VersionRef']; label?: string }) {
  return <Link to={assetRoute} params={version.assetRef} search={{ versionId: version.immutableVersionId }} className={textLink}>
    {label ?? `${version.assetRef.assetType}/${version.assetRef.stableId}@${version.immutableVersionId}`}
  </Link>
}

function VersionDefinition({ version }: { version: CatalogVersion }) {
  const { t } = useTranslation()
  const workflow = version.descriptor?.workflow
  const contract = version.descriptor?.contract
  if (!workflow && !contract) return null
  return <section className={`${catalogSection} space-y-3`}>
    <h3 className={sectionTitle}>{t(workflow ? 'assetCatalog.governance.workflow' : 'assetCatalog.governance.contract')}</h3>
    {workflow && <>
      <dl className="grid gap-3 sm:grid-cols-3">
        {(['goal', 'trigger', 'entryStepId'] as const).map(name =>
          <DefinitionField key={name} label={t(`assetCatalog.governance.fields.${name}`)} value={workflow[name]} />)}
      </dl>
      <ul className="space-y-2">
        {workflow.steps.map(step => <li key={step.stepId} className="rounded-md border p-3 text-sm">
          <p className="break-all font-medium">{step.stepId} · {step.type}</p>
          <dl className="mt-2 grid gap-3 sm:grid-cols-3">
            <DefinitionField label={t('assetCatalog.governance.dependsOn')} value={step.dependsOn.join(', ') || t('runGovernance.na')} />
            <DefinitionField label={t('assetCatalog.governance.humanConfirmation')}
              value={t(step.humanConfirmation ? 'assetCatalog.governance.required' : 'assetCatalog.governance.optional')} />
            <DefinitionField label={t('assetCatalog.governance.errorHandoff')} value={step.errorHandoff} />
          </dl>
        </li>)}
      </ul>
    </>}
    {contract && <dl className="grid gap-3 sm:grid-cols-2">
      {Object.entries(contract).map(([name, value]) => <DefinitionField key={name}
        label={t(`assetCatalog.governance.fields.${name}`)} value={value} />)}
    </dl>}
  </section>
}

function DefinitionField({ label, value }: { label: string; value: string }) {
  return <div className="min-w-0 text-sm">
    <dt className="text-muted-foreground">{label}</dt>
    <dd className="break-words whitespace-pre-wrap">{value}</dd>
  </div>
}

function RelationPanel({ actor, registry, version }: VersionContext) {
  const { t } = useTranslation()
  const [direction, setDirection] = useState<Lens>('dependencies')
  const [depth, setDepth] = useState(1)
  const [page, setPage] = useState(0)
  const query = useQuery(catalogApi.relations(actor, registry, version.versionRef, direction, depth, page))
  const choices = ['dependencies', 'impact'] as const
  const result = hasAuthorizedData(query) ? query.data : undefined

  return <section className={`${catalogSection} space-y-4`}>
    <h2 className={sectionTitle}>{t('assetCatalog.governance.relations')}</h2>
    <div className="grid gap-3 sm:grid-cols-2">
      <CatalogSelect label={t('assetCatalog.governance.direction')} value={direction}
        onChange={value => { setDirection(choices.find(option => option === value) ?? 'dependencies'); setPage(0) }}
        options={choices.map(value => ({ value, label: t(`assetCatalog.governance.${value}`) }))} />
      <CatalogSelect label={t('assetCatalog.governance.depth')} value={String(depth)}
        onChange={value => { setDepth(Number(value)); setPage(0) }}
        options={['1', '2', '3', '4', '5'].map(value => ({ value, label: value }))} />
    </div>
    {(query.isPending || query.fetchStatus !== 'idle') && <CatalogLoading />}
    {query.isError && <CatalogError error={query.error} retry={() => void query.refetch()} />}
    {result && <>
      {!result.items.length ? <p className="text-sm text-muted-foreground">{t('assetCatalog.governance.noRelations')}</p>
        : <Table>
          <TableHeader><TableRow>
            <TableHead scope="col">{t('assetCatalog.fields.resolvedVersion')}</TableHead>
            <TableHead scope="col">{t('assetCatalog.fields.ownerId')}</TableHead>
            <TableHead scope="col">{t('assetCatalog.governance.direction')}</TableHead>
            <TableHead scope="col">{t('assetCatalog.governance.depth')}</TableHead>
          </TableRow></TableHeader>
          <TableBody>{result.items.map(item => <TableRow key={JSON.stringify(item.versionRef)}>
            <TableCell><ExactVersion version={item.versionRef} label={`${item.name} · ${item.resolvedVersion}`} />
              <p className="text-xs text-muted-foreground">{item.versionRef.immutableVersionId}</p></TableCell>
            <TableCell className="break-all">{item.ownerId ?? t('assetCatalog.unassigned')}</TableCell>
            <TableCell><EdgeList edges={item.edges} /></TableCell>
            <TableCell className="tabular-nums">{item.depth}</TableCell>
          </TableRow>)}</TableBody>
        </Table>}
      {result.truncated && <p role="status" className="text-sm text-muted-foreground">{t('assetCatalog.governance.truncated')}</p>}
      {result.total > result.size && result.items.length > 0 && <Pagination page={page}
        totalPages={Math.ceil(result.total / result.size)} onPageChange={setPage} mobileCompact />}
      {!!page && !result.items.length && <Button type="button" variant="outline" size="sm" onClick={() => setPage(0)}>
        {t('assetCatalog.firstPage')}
      </Button>}
    </>}
  </section>
}

function EdgeList({ edges, showTarget = false }: { edges: Schema['Edge'][]; showTarget?: boolean }) {
  const { t } = useTranslation()
  if (!edges.length) return <p className="text-sm text-muted-foreground">{t('assetCatalog.governance.noRelations')}</p>
  return <ul className="space-y-1 text-sm">
    {edges.map(edge => <li key={JSON.stringify(edge)}>
      <span>{t(`assetCatalog.governance.edge.${edge.kind}`)} · {edge.role}</span>
      <span className="text-muted-foreground">{edge.stepId ? ` · ${edge.stepId}` : ''} · {
        t(edge.required ? 'assetCatalog.governance.required' : 'assetCatalog.governance.optional')
      }</span>
      {showTarget && <div><ExactVersion version={edge.to} /></div>}
    </li>)}
  </ul>
}

function VersionComparison({ actor, registry, version, baseline }: VersionContext & { baseline?: string }) {
  const { t } = useTranslation()
  const [against, setAgainst] = useState('')
  const query = useQuery(catalogApi.diff(actor, registry, version.versionRef, against))
  const differs = baseline && baseline !== version.versionRef.immutableVersionId
  const diff = hasAuthorizedData(query) ? query.data : undefined

  return <section className={`${catalogSection} space-y-3`}>
    <h2 className={sectionTitle}>{t('assetCatalog.governance.compare')}</h2>
    <form className="flex flex-wrap items-end gap-3" onSubmit={event => {
      event.preventDefault()
      setAgainst(field(new FormData(event.currentTarget), 'against'))
    }}>
      <RunField label={t('assetCatalog.governance.against')} name="against" required pattern={opaqueIdPattern} />
      <Button type="submit" variant="outline">{t('assetCatalog.governance.compareAction')}</Button>
      {differs && <Button type="button" variant="ghost" onClick={() => setAgainst(baseline)}>{t('assetCatalog.governance.compareApproved')}</Button>}
    </form>
    {against === version.versionRef.immutableVersionId && <p role="status" className="text-sm">{t('assetCatalog.governance.sameVersion')}</p>}
    {query.fetchStatus !== 'idle' && <CatalogLoading />}
    {query.isError && <CatalogError error={query.error} retry={() => void query.refetch()} />}
    {diff && <div className="grid gap-4 sm:grid-cols-2">
      <div className="min-w-0 space-y-2 text-sm">
        <h3 className="font-semibold">{t('assetCatalog.governance.before')}</h3>
        <ExactVersion version={diff.before.versionRef} label={diff.before.resolvedVersion} />
        <p className="break-words whitespace-pre-wrap">{diff.before.descriptor?.description ?? diff.before.sourceSnapshot.externalRevision}</p>
        <VersionDefinition version={diff.before} />
        <h4 className="font-medium">{t('assetCatalog.governance.removed')}</h4>
        <EdgeList edges={diff.removedEdges} showTarget />
      </div>
      <div className="min-w-0 space-y-2 text-sm">
        <h3 className="font-semibold">{t('assetCatalog.governance.after')}</h3>
        <ExactVersion version={diff.after.versionRef} label={diff.after.resolvedVersion} />
        <p className="break-words whitespace-pre-wrap">{diff.after.descriptor?.description ?? diff.after.sourceSnapshot.externalRevision}</p>
        <VersionDefinition version={diff.after} />
        <h4 className="font-medium">{t('assetCatalog.governance.added')}</h4>
        <EdgeList edges={diff.addedEdges} showTarget />
      </div>
    </div>}
  </section>
}

function VersionReview({ actor, registry, asset, version }: VersionContext & { asset: CatalogAsset }) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const [decision, setDecision] = useState('')
  const allowed: readonly Schema['ReviewRequest']['decision'][] = decisions[version.governanceState]
  const canSubmit = asset.canDraft && version.governanceState === 'draft'
  const canReview = asset.canReview && allowed.length > 0
  const mutationKey = [...catalogApi.scope(actor, registry), 'review', version.versionRef, version.revision]
  const filter = { mutationKey, exact: true }
  const pending = useIsMutating(filter) > 0
  const write = useMutation({
    mutationKey,
    mutationFn: async (action: 'submit' | Schema['ReviewRequest']['decision']) => {
      if (version.revision == null) return
      if (action === 'submit') await catalogApi.submit(version.versionRef, version.revision)
      else await catalogApi.review(version.versionRef, { decision: action, expectedRevision: version.revision })
    },
    meta: { skipGlobalErrorHandler: true },
    onSuccess: () => client.invalidateQueries({ queryKey: catalogApi.scope(actor, registry) }),
  })

  function submit(action: 'submit' | Schema['ReviewRequest']['decision']) {
    if (!client.isMutating(filter)) write.mutate(action)
  }

  function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const chosen = allowed.find(value => value === decision)
    if (chosen) submit(chosen)
  }

  if (version.revision == null || (!canSubmit && !canReview)) return null
  return <section className={`${catalogSection} space-y-3`}>
    <h2 className={sectionTitle}>{t('assetCatalog.governance.review')}</h2>
    {canSubmit && <Button type="button" disabled={pending} onClick={() => submit('submit')}>
      {t('assetCatalog.governance.submit')}
    </Button>}
    {canReview && <form className="flex flex-wrap items-end gap-3" onSubmit={review}>
      <CatalogSelect label={t('assetCatalog.governance.decision')} value={decision} onChange={setDecision} required
        placeholder={t('assetCatalog.select')} options={allowed.map(value => ({ value, label: t(`assetCatalog.governance.actions.${value}`) }))} />
      <Button type="submit" disabled={!decision || pending}>{t('assetCatalog.governance.applyDecision')}</Button>
    </form>}
    {write.isError && <CatalogError error={write.error} retry={() => void client.invalidateQueries({ queryKey: catalogApi.scope(actor, registry) })} />}
  </section>
}

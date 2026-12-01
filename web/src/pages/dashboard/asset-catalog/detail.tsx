import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { useLayoutEffect, useRef, useState, type ReactNode, type FormEvent } from 'react'
import { useMutation, useMutationState, useQuery, useQueryClient } from '@tanstack/react-query'
import { getRouteApi, Link, useRouter } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { ApiError } from '@/api/client'
import { catalogApi, type CatalogAsset, type CatalogVersion, type DraftInput } from '@/features/asset-catalog/api'
import { runsRoute } from '@/features/run-governance/search'
import { VersionFeedbackPanel } from '../run-governance/feedback'
import { DashboardPageHeader } from '@/shared/components/dashboard-page-header'
import { Pagination } from '@/shared/components/pagination'
import { Button, buttonVariants } from '@/shared/ui/button'
import { DraftFields, versionInput } from './draft-fields'
import { VersionGovernance } from './version-governance'
import { assetRoute, CatalogBackLink, CatalogError, CatalogLoading, CatalogSession, catalogSection, sectionTitle, textLink } from './shared'

const route = getRouteApi(assetRoute)
type DraftEdits = Map<string, Map<string, string>>

export function AssetCatalogDetailPage() {
  return <div className="min-w-0 space-y-6">
    <CatalogBackLink />
    <CatalogSession>{(actor, capability) => <AssetDetails actor={actor} registry={capability.registryId} />}</CatalogSession>
  </div>
}

function AssetDetails({ actor, registry }: { actor: string; registry: string }) {
  const { t } = useTranslation()
  const { assetType, stableId } = route.useParams()
  const { versionId } = route.useSearch()
  const ref = { assetType, stableId }
  const asset = useQuery(catalogApi.asset(actor, registry, ref))
  const draftEdits = useRef<DraftEdits>(new Map()).current
  if (asset.isError) {
    if (versionId && asset.error instanceof ApiError && asset.error.status === 404) {
      return <SelectedVersion key={JSON.stringify([assetType, stableId, versionId])}
        actor={actor} registry={registry} ref={ref} versionId={versionId} draftEdits={draftEdits} />
    }
    return <CatalogError error={asset.error} retry={() => void asset.refetch()} />
  }
  if (!hasAuthorizedData(asset)) return <CatalogLoading />
  return <div className="space-y-6">
    <DashboardPageHeader title={asset.data.name}
      subtitle={t(`assetCatalog.assetType.${asset.data.assetRef.assetType}`)}
      actions={<div className="flex flex-wrap gap-2">
        <NativeLink asset={asset.data} />
        <AssetRunsLink assetRef={asset.data.assetRef} />
      </div>} />
    <AssetMetadata asset={asset.data} />
    <VersionHistory actor={actor} registry={registry} asset={asset.data} draftEdits={draftEdits} />
  </div>
}

function AssetRunsLink({ assetRef, versionId }: { assetRef: CatalogAsset['assetRef']; versionId?: string }) {
  const { t } = useTranslation()
  return <Link to={runsRoute} className={buttonVariants({ variant: 'outline' })} search={{
    assetType: assetRef.assetType,
    stableId: assetRef.stableId,
    immutableVersionId: versionId,
  }}>{t(versionId ? 'runGovernance.openVersionRuns' : 'runGovernance.openAssetRuns')}</Link>
}

function NativeLink({ asset, version }: { asset: CatalogAsset; version?: CatalogVersion }) {
  const { t } = useTranslation()
  if (asset.sourceMode !== 'native_registry') return null
  const style = buttonVariants({ variant: 'outline' })
  const namespace = asset.namespace
  if (!asset.nativeLocation) {
    return <Link to="/space/$namespace" params={{ namespace }} className={style}>{t('assetCatalog.openNamespace')}</Link>
  }
  const params = { namespace, slug: asset.nativeLocation.slug }
  const search = { version: version?.resolvedVersion ?? asset.nativeLocation.version ?? undefined }
  return asset.assetRef.assetType === 'suite' ? (
    <Link to="/suite/$namespace/$slug" params={params} search={search} className={style}>{t('assetCatalog.openSuite')}</Link>
  ) : (
    <Link to="/space/$namespace/$slug" params={params} search={search} className={style}>{t('assetCatalog.openSkill')}</Link>
  )
}

function AssetMetadata({ asset }: { asset: CatalogAsset }) {
  const { t, i18n } = useTranslation()
  const health = asset.sourceHealth
  return <section aria-labelledby="asset-metadata" className={`${catalogSection} space-y-4`}>
    <h2 id="asset-metadata" className={sectionTitle}>{t('assetCatalog.details')}</h2>
    <Metadata items={[
      ['stableId', asset.assetRef.stableId], ['registryId', asset.assetRef.registryId], ['namespace', asset.namespace],
      ['businessCategory', asset.businessCategory], ['creatorId', asset.creatorId],
      ['ownerId', asset.ownerId ?? t('assetCatalog.unassigned')],
      ['maintainerIds', asset.maintainerIds.join(', ') || undefined],
      ['risk', asset.risk && t(`assetCatalog.risk.${asset.risk}`)],
      ['visibility', t(`assetCatalog.visibility.${asset.visibility}`)],
      ['sourceMode', t(`assetCatalog.sourceMode.${asset.sourceMode}`)],
      ['authorityId', asset.authorityId],
      ...(asset.externalAssetId ? [['externalAssetId', asset.externalAssetId] satisfies [string, ReactNode]] : []),
      ['state', t(`assetCatalog.state.${asset.state}`)],
      ['approvedVersion', asset.approvedVersionRef ? <Link to={assetRoute} params={asset.assetRef}
        search={{ versionId: asset.approvedVersionRef.immutableVersionId }} className={textLink}>
        {asset.approvedVersionRef.immutableVersionId}</Link> : t('assetCatalog.noApproval')],
      ['sourceHealth', t(`assetCatalog.health.${health.state}`)], ['observedRevision', health.observedRevision],
      ['checkedAt', health.checkedAt && new Intl.DateTimeFormat(i18n.resolvedLanguage, {
        dateStyle: 'medium', timeStyle: 'short',
      }).format(new Date(health.checkedAt))],
    ]} />
  </section>
}

function Metadata({ items }: { items: [string, ReactNode][] }) {
  const { t } = useTranslation()
  return <dl className="grid grid-cols-1 gap-4 text-sm sm:grid-cols-2 xl:grid-cols-3">
    {items.map(([label, value]) => (
      <div key={label} className="min-w-0">
        <dt className="text-xs font-medium text-muted-foreground">{t(`assetCatalog.fields.${label}`)}</dt>
        <dd className="mt-1 break-words whitespace-pre-wrap [overflow-wrap:anywhere]">{value ?? t('assetCatalog.unknown')}</dd>
      </div>
    ))}
  </dl>
}

function VersionHistory({ actor, registry, asset, draftEdits }: {
  actor: string; registry: string; asset: CatalogAsset; draftEdits: DraftEdits
}) {
  const { t } = useTranslation()
  const ref = asset.assetRef
  const { versionId, versionPage = 0 } = route.useSearch()
  const navigate = route.useNavigate()
  const history = useQuery(catalogApi.versions(actor, registry, ref, versionPage))
  return <>
    <section aria-labelledby="asset-versions" className={`${catalogSection} space-y-3`}>
      <h2 id="asset-versions" className={sectionTitle}>{t('assetCatalog.versions')}</h2>
      {!history.isError && !hasAuthorizedData(history) && <CatalogLoading />}
      {history.isError && <CatalogError error={history.error} retry={() => void history.refetch()} />}
      {hasAuthorizedData(history) && <>
        <ul className="divide-y divide-border">
          {history.data.items.map(version => <li key={version.versionRef.immutableVersionId}
            className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
            <Link to={assetRoute} params={ref} search={{ versionId: version.versionRef.immutableVersionId, versionPage }}
              className={textLink} aria-current={versionId === version.versionRef.immutableVersionId ? 'true' : undefined}>
              {version.resolvedVersion}
            </Link>
            <span className="text-muted-foreground">{version.nativeState === 'DELETED'
              ? t('assetCatalog.nativeState.DELETED') : t(`assetCatalog.state.${version.governanceState}`)}</span>
          </li>)}
        </ul>
        {!history.data.items.length && <p className="text-sm text-muted-foreground">{t('assetCatalog.noVersions')}</p>}
        {versionPage > 0 && !history.data.items.length && (
          <Button type="button" variant="outline" onClick={() => void navigate({ search: { versionPage: 0, versionId } })}>
            {t('assetCatalog.firstPage')}
          </Button>
        )}
        {history.data.total > history.data.size && history.data.items.length > 0 && (
          <Pagination compact mobileCompact page={versionPage}
            totalPages={Math.ceil(history.data.total / history.data.size)}
            onPageChange={page => void navigate({ search: { versionId, versionPage: page } })} />
        )}
      </>}
    </section>
    {versionId && <SelectedVersion key={JSON.stringify([ref.assetType, ref.stableId, versionId])}
      actor={actor} registry={registry} ref={ref} asset={asset} versionId={versionId} draftEdits={draftEdits} />}
    {asset.canDraft && <VersionForm key={JSON.stringify(ref)} actor={actor} registry={registry} asset={asset} draftEdits={draftEdits} />}
  </>
}

function SelectedVersion({ actor, registry, ref, asset, versionId, draftEdits }: {
  actor: string; registry: string; ref: { assetType: string; stableId: string }; asset?: CatalogAsset; versionId: string
  draftEdits: DraftEdits
}) {
  const { t } = useTranslation()
  const selected = useQuery(catalogApi.version(actor, registry, ref, versionId))
  if (selected.isError) return <CatalogError error={selected.error} retry={() => void selected.refetch()} />
  if (!hasAuthorizedData(selected)) return <CatalogLoading />
  const version = selected.data
  const deleted = version.nativeState === 'DELETED'
  if (!asset && !deleted) return <CatalogError error={new ApiError('', 404)} />
  return <>
    <section className={`${catalogSection} space-y-4`} aria-labelledby="asset-version-details">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="asset-version-details" className={sectionTitle}>{version.resolvedVersion}</h2>
        <div className="flex flex-wrap gap-2">
          {asset && !deleted && <NativeLink asset={asset} version={version} />}
          <AssetRunsLink assetRef={version.versionRef.assetRef} versionId={version.versionRef.immutableVersionId} />
        </div>
      </div>
      <Metadata items={[
        ['immutableVersionId', version.versionRef.immutableVersionId],
        ['state', t(`assetCatalog.state.${version.governanceState}`)],
        ['nativeState', version.nativeState ? t(`assetCatalog.nativeState.${version.nativeState}`, { defaultValue: version.nativeState }) : null],
        ['externalRevision', version.sourceSnapshot.externalRevision],
        ['packageFingerprint', version.sourceSnapshot.packageFingerprint],
        ['complianceSnapshotDigest', version.sourceSnapshot.complianceSnapshotDigest],
        ['testEvidenceRefs', version.testEvidenceRefs.length
          ? <ul>{version.testEvidenceRefs.map(ref => <li key={ref}>{ref}</li>)}</ul>
          : t('assetCatalog.noEvidence')],
        ...(version.descriptor ? [['description', version.descriptor.description] satisfies [string, ReactNode]] : []),
      ]} />
    </section>
    <VersionGovernance actor={actor} registry={registry} asset={asset} version={version} />
    <VersionFeedbackPanel actor={actor} version={version.versionRef} />
    {asset?.canDraft && version.governanceState === 'draft' && version.revision !== null && (
      <VersionForm key={version.revision} actor={actor} registry={registry} asset={asset} version={version} draftEdits={draftEdits} />
    )}
  </>
}

function VersionForm({ actor, registry, asset, version, draftEdits }: {
  actor: string; registry: string; asset: CatalogAsset; version?: CatalogVersion; draftEdits: DraftEdits
}) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const navigate = route.useNavigate()
  const router = useRouter()
  const external = asset.sourceMode === 'external'
  const draftKey = JSON.stringify([asset.assetRef, version?.versionRef.immutableVersionId, version?.revision])
  const mutationKey = [...catalogApi.scope(actor, registry), 'save-version', draftKey]
  const mutationFilter = { mutationKey, exact: true }
  const [invalidDefinition, setInvalidDefinition] = useState(false)
  const mutation = useMutation({
    mutationKey,
    mutationFn: ({ input }: { input: DraftInput; returnHref: string }) => version && version.revision !== null
      ? catalogApi.editVersion(version.versionRef, input, version.revision)
      : catalogApi.addVersion(asset.assetRef, input),
    retry: false,
    meta: { skipGlobalErrorHandler: true },
    onSuccess: async (saved, { returnHref }) => {
      draftEdits.delete(draftKey)
      if (router.state.location.href === returnHref) {
        void navigate({ search: { versionId: saved.versionRef.immutableVersionId } })
      }
      await client.invalidateQueries({ queryKey: catalogApi.scope(actor, registry) })
    },
  })
  // The mutation cache outlives the form while its asset and version are reauthorized.
  const state = useMutationState({ filters: mutationFilter }).at(-1)
  const isPending = state?.status === 'pending'
  const formRef = useRef<HTMLFormElement>(null)
  useLayoutEffect(() => {
    if (!version && state?.status === 'success') formRef.current?.reset()
  }, [state, version])
  const initial = version && {
    resolvedVersion: version.resolvedVersion,
    descriptor: version.descriptor,
    externalRevision: version.sourceSnapshot.externalRevision ?? undefined,
    edges: version.edges.map(({ to, kind, required, role, stepId, displaySnapshot }) => ({
      to, kind, required, role, stepId: stepId ?? undefined, displaySnapshot: displaySnapshot ?? undefined,
    })),
  }

  function rememberEdit(event: FormEvent<HTMLFormElement>) {
    const field = event.target
    if (!(field instanceof HTMLInputElement || field instanceof HTMLTextAreaElement)) return
    const values = draftEdits.get(draftKey) ?? new Map<string, string>()
    values.set(field.name, field.value)
    draftEdits.set(draftKey, values)
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (client.isMutating(mutationFilter)) return
    const input = versionInput(new FormData(event.currentTarget), external, asset.assetRef.assetType, initial)
    setInvalidDefinition(!input)
    if (!input) return
    mutation.mutate({ input, returnHref: router.state.location.href })
  }

  return <form ref={formRef} onSubmit={submit} onChange={rememberEdit} className={`${catalogSection} max-w-2xl`} aria-busy={isPending}>
    <fieldset disabled={isPending} className="grid gap-4">
      <legend className={`${sectionTitle} mb-3`}>{t(version ? 'assetCatalog.editDraft' : 'assetCatalog.addVersion')}</legend>
      <DraftFields external={external} assetType={asset.assetRef.assetType} ownerId={asset.ownerId ?? actor}
        initial={initial} edits={draftEdits.get(draftKey)} />
      {invalidDefinition && <p role="alert" className="text-sm text-destructive">{t('assetCatalog.governance.invalidDefinition')}</p>}
      {state?.status === 'error' && <CatalogError error={state.error} />}
      {state?.status === 'success' && <p role="status" className="text-sm">{t('assetCatalog.saved')}</p>}
      <div><Button type="submit">{t(isPending ? 'assetCatalog.saving' : 'assetCatalog.saveDraft')}</Button></div>
    </fieldset>
  </form>
}

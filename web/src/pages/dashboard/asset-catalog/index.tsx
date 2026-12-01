import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { useQuery } from '@tanstack/react-query'
import { getRouteApi, Link } from '@tanstack/react-router'
import { type FormEvent, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { DashboardPageHeader } from '@/shared/components/dashboard-page-header'
import { Pagination } from '@/shared/components/pagination'
import { Button, buttonVariants } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { assetTypes, catalogApi, readCatalogSearch, sourceModes, states, type CatalogCapabilities, type CatalogFilters, type Summary } from '@/features/asset-catalog/api'
import { assetRoute, catalogRoute, catalogSection, CatalogError, CatalogLoading, CatalogSelect, CatalogSession, createRoute, sectionTitle, textLink } from './shared'

const route = getRouteApi(catalogRoute)
const all = '__all__'
const textFields = ['q', 'namespace', 'ownerId', 'businessCategory'] as const
const options = { assetType: assetTypes, state: states, sourceMode: sourceModes }
const columns = ['name', 'assetType', 'namespace', 'ownerId', 'state', 'sourceMode'] as const

export function AssetCatalogPage() {
  return <div className="min-w-0 space-y-6">
    <CatalogSession>{(actor, capability) => <Catalog actor={actor} capability={capability} />}</CatalogSession>
  </div>
}

function Catalog({ actor, capability }: { actor: string; capability: CatalogCapabilities }) {
  const { t } = useTranslation()
  const { page, ...filters } = route.useSearch()
  const navigate = route.useNavigate()
  const list = useQuery(catalogApi.list(actor, capability.registryId, filters, page))
  const summary = useQuery(catalogApi.summary(actor, capability.registryId, filters))
  const apply = (next: CatalogFilters) => void navigate({ search: { ...next, page: 0 } })

  return <>
    <DashboardPageHeader title={t('assetCatalog.title')} actions={capability.draftNamespaces.length > 0 && (
      <Link to={createRoute} className={buttonVariants()}>{t('assetCatalog.register')}</Link>
    )} />
    <CatalogFiltersForm key={JSON.stringify(filters)} filters={filters} onApply={apply} />
    {!summary.isError && !hasAuthorizedData(summary) && <CatalogLoading />}
    {summary.isError && <CatalogError error={summary.error} retry={() => void summary.refetch()} />}
    {hasAuthorizedData(summary) && <CatalogSummary summary={summary.data} />}
    <section aria-labelledby="catalog-results" className="min-w-0 space-y-3">
      <h2 id="catalog-results" className={sectionTitle}>{t('assetCatalog.results')}</h2>
      {!list.isError && !hasAuthorizedData(list) && <CatalogLoading />}
      {list.isError && <CatalogError error={list.error} retry={() => void list.refetch()} />}
      {hasAuthorizedData(list) && <>
        <p role="status" className="text-sm text-muted-foreground">{t('assetCatalog.resultsCount', { count: list.data.total })}</p>
        <div className="rounded-lg border border-border">
          <Table className="min-w-[40rem]">
            <TableHeader><TableRow>
              {columns.map(key => <TableHead scope="col" className="h-9 bg-muted/40 py-2 text-[13px]" key={key}>{t(`assetCatalog.fields.${key}`)}</TableHead>)}
            </TableRow></TableHeader>
            <TableBody>
              {list.data.items.map(asset => (
                <TableRow key={`${asset.assetRef.assetType}/${asset.assetRef.stableId}`}>
                  <TableCell className="min-w-40 break-words py-2 font-medium">
                    <Link to={assetRoute} params={asset.assetRef} className={textLink}>{asset.name}</Link>
                  </TableCell>
                  <TableCell className="py-2">{t(`assetCatalog.assetType.${asset.assetRef.assetType}`)}</TableCell>
                  <TableCell className="break-all py-2">{asset.namespace}</TableCell>
                  <TableCell className="break-all py-2">{asset.ownerId ?? t('assetCatalog.unassigned')}</TableCell>
                  <TableCell className="py-2">{t(`assetCatalog.state.${asset.state}`)}</TableCell>
                  <TableCell className="py-2">{t(`assetCatalog.sourceMode.${asset.sourceMode}`)}</TableCell>
                </TableRow>
              ))}
              {list.data.items.length === 0 && <TableRow>
                <TableCell colSpan={columns.length} className="py-6 text-center text-muted-foreground">
                  {t('assetCatalog.empty')}
                </TableCell>
              </TableRow>}
            </TableBody>
          </Table>
        </div>
        {page > 0 && list.data.items.length === 0 && (
          <Button variant="outline" onClick={() => apply(filters)}>{t('assetCatalog.firstPage')}</Button>
        )}
        {list.data.total > list.data.size && list.data.items.length > 0 && (
          <Pagination page={page} totalPages={Math.ceil(list.data.total / list.data.size)} compact mobileCompact
            onPageChange={next => void navigate({ search: { ...filters, page: next } })} />
        )}
      </>}
    </section>
  </>
}

function CatalogFiltersForm({ filters, onApply }: { filters: CatalogFilters; onApply: (filters: CatalogFilters) => void }) {
  const { t } = useTranslation()
  const [draft, setDraft] = useState<Partial<Record<keyof CatalogFilters, string>>>(filters)
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    onApply(readCatalogSearch(draft))
  }

  return (
    <form onSubmit={submit} className={`${catalogSection} space-y-4`} aria-label={t('assetCatalog.filters')}>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
        {textFields.map(key => <div className="grid min-w-0 gap-2" key={key}>
          <Label htmlFor={`catalog-${key}`}>{t(`assetCatalog.fields.${key}`)}</Label>
          <Input id={`catalog-${key}`} type={key === 'q' ? 'search' : 'text'} maxLength={256}
            value={draft[key] ?? ''} onChange={event => setDraft({ ...draft, [key]: event.target.value })} />
        </div>)}
        {Object.entries(options).map(([key, values]) => (
          <CatalogSelect key={key} label={t(`assetCatalog.fields.${key}`)}
            value={Object.entries(draft).find(([field]) => key === field)?.[1] || all}
            options={[{ value: all, label: t('assetCatalog.all') }, ...values.map(value => ({
              value, label: t(`assetCatalog.${key}.${value}`),
            }))]} onChange={value => setDraft({ ...draft, [key]: value === all ? undefined : value })} />
        ))}
      </div>
      <div className="flex flex-wrap gap-2">
        <Button type="submit">{t('assetCatalog.apply')}</Button>
        <Button type="button" variant="outline" onClick={() => { setDraft({}); onApply({}) }}>{t('assetCatalog.reset')}</Button>
      </div>
    </form>
  )
}

function CatalogSummary({ summary }: { summary: Summary }) {
  const { t, i18n } = useTranslation()
  const number = new Intl.NumberFormat(i18n.resolvedLanguage)
  return <section className={`${catalogSection} space-y-4`} aria-labelledby="catalog-summary">
    <h2 id="catalog-summary" className={sectionTitle}>{t('assetCatalog.summary')}</h2>
    <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
      {[
        ['total', summary.total], ['approved', summary.byState.approved ?? 0],
        ['pending', summary.byState.pending ?? 0], ['pendingDependencies', summary.pendingDependencies],
      ].map(([label, count]) => (
        <div key={label} className="min-w-0 rounded-md bg-muted/40 p-3">
          <dt className="break-words text-xs text-muted-foreground">{t(`assetCatalog.metrics.${label}`)}</dt>
          <dd className="mt-1 text-lg font-semibold tabular-nums">{typeof count === 'number' ? number.format(count) : t('assetCatalog.unknown')}</dd>
        </div>
      ))}
    </dl>
    <div className="grid gap-4 md:grid-cols-2">
      <details>
        <summary className="cursor-pointer text-sm font-medium">{t('assetCatalog.fields.assetType')}</summary>
        <dl className="mt-2 space-y-1 text-sm">
          {assetTypes.map(type => <div className="flex justify-between gap-3" key={type}>
            <dt>{t(`assetCatalog.assetType.${type}`)}</dt><dd>{number.format(summary.byType[type] ?? 0)}</dd>
          </div>)}
        </dl>
      </details>
      <details>
        <summary className="cursor-pointer text-sm font-medium">{t('assetCatalog.fields.ownerId')}</summary>
        <dl className="mt-2 max-h-56 space-y-1 overflow-auto text-sm">
          <div className="flex justify-between gap-3">
            <dt>{t('assetCatalog.unassigned')}</dt><dd>{number.format(summary.ownerUnassigned)}</dd>
          </div>
          {Object.entries(summary.byOwner).sort(([a], [b]) => a.localeCompare(b)).map(([owner, count]) => (
            <div className="flex justify-between gap-3" key={owner}><dt className="break-all">{owner}</dt><dd>{number.format(count)}</dd></div>
          ))}
        </dl>
      </details>
    </div>
  </section>
}

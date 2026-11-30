import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { assetTypes } from '@/features/asset-catalog/api'
import { catalogIdentifierPattern, identifierPattern, runEvidence, runStates, type RunFilters } from '@/features/run-governance/search'
import { governanceTimeZone, runUtcInstant, runWallTime } from '@/features/run-governance/time'
import { Button } from '@/shared/ui/button'
import { CatalogSelect, catalogSection, sectionTitle } from '../asset-catalog/shared'
import { RunField, formText } from './shared'

const any = '__any__'

export function RunFilterForm({ filters, onApply }: { filters: RunFilters; onApply: (filters: RunFilters) => void }) {
  const { t } = useTranslation()
  const [assetType, setAssetType] = useState<string>(filters.assetType ?? any)
  const [state, setState] = useState(filters.state ?? any)
  const [evidence, setEvidence] = useState(filters.evidence ?? any)
  const [error, setError] = useState<'period' | 'stableId'>()
  const withAny = (values: readonly string[], translation: string) => [
    { value: any, label: t('assetCatalog.all') },
    ...values.map(value => ({ value, label: t(`${translation}.${value}`) })),
  ]

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const fromText = formText(form, 'from')
    const toText = formText(form, 'to')
    const from = runUtcInstant(fromText)
    const to = runUtcInstant(toText)
    if ((fromText || toText) && (!from || !to || Date.parse(to) <= Date.parse(from))) {
      setError('period')
      return
    }
    const stableId = formText(form, 'stableId')
    const immutableVersionId = formText(form, 'immutableVersionId')
    if (immutableVersionId && !stableId) {
      setError('stableId')
      return
    }
    setError(undefined)
    onApply({
      from,
      to,
      assetType: assetTypes.find(value => assetType === value),
      stableId: stableId || undefined,
      immutableVersionId: immutableVersionId || undefined,
      sourceId: formText(form, 'sourceId') || undefined,
      actorId: formText(form, 'actorId') || undefined,
      state: state !== any ? state : undefined,
      evidence: evidence !== any ? evidence : undefined,
    })
  }

  return <form className={`${catalogSection} grid gap-4`} onSubmit={apply}>
    <h2 className={sectionTitle}>{t('runGovernance.filters')}</h2>
    <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <RunField type="datetime-local" step="1" name="from" defaultValue={filters.from ? runWallTime(filters.from) : undefined}
        label={t('runGovernance.fields.from', { zone: governanceTimeZone })} />
      <RunField type="datetime-local" step="1" name="to" defaultValue={filters.to ? runWallTime(filters.to) : undefined}
        label={t('runGovernance.fields.to', { zone: governanceTimeZone })} />
      <CatalogSelect label={t('assetCatalog.fields.assetType')} value={assetType}
        onChange={setAssetType} options={withAny(assetTypes, 'assetCatalog.assetType')} />
      <RunField name="stableId" defaultValue={filters.stableId} label={t('runGovernance.fields.stableId')}
        disabled={assetType === any} pattern={catalogIdentifierPattern} />
      <RunField name="immutableVersionId" defaultValue={filters.immutableVersionId} label={t('runGovernance.fields.version')}
        disabled={assetType === any} pattern={catalogIdentifierPattern} />
      <RunField name="sourceId" defaultValue={filters.sourceId} label={t('runGovernance.sources.id')} pattern={identifierPattern} />
      <CatalogSelect label={t('runGovernance.fields.evidence')} value={evidence}
        onChange={setEvidence} options={withAny(runEvidence, 'runGovernance.evidence')} />
      <CatalogSelect label={t('runGovernance.fields.state')} value={state}
        onChange={setState} options={withAny(runStates, 'runGovernance.state')} />
      <RunField name="actorId" maxLength={128} defaultValue={filters.actorId} label={t('runGovernance.fields.actor')} />
    </div>
    {error && <p role="alert" className="text-sm text-destructive">{t(`runGovernance.errors.${error}`, { zone: governanceTimeZone })}</p>}
    <div className="flex flex-wrap gap-2">
      <Button type="submit">{t('assetCatalog.apply')}</Button>
      <Button type="button" variant="outline" onClick={() => onApply({})}>{t('assetCatalog.reset')}</Button>
    </div>
  </form>
}

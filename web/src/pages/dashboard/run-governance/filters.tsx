import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { assetTypes } from '@/features/asset-catalog/api'
import { catalogIdentifierPattern, identifierPattern, runEvidence, runSearchInstant, runStates, type RunFilterSearch } from '@/features/run-governance/search'
import { governanceTimeZone, runUtcInstant, runWallTime } from '@/features/run-governance/time'
import { Button } from '@/shared/ui/button'
import { CatalogSelect, catalogSection, sectionTitle } from '../asset-catalog/shared'
import { RunField, formText } from './shared'

const any = '__any__'

export function RunFilterForm({ filters, onApply }: { filters: RunFilterSearch; onApply: (filters: RunFilterSearch) => void }) {
  const { t } = useTranslation()
  const [assetType, setAssetType] = useState(filters.assetType || any)
  const [state, setState] = useState(filters.state || any)
  const [evidence, setEvidence] = useState(filters.evidence || any)
  const [error, setError] = useState<'period' | 'stableId'>()
  const withAny = (values: readonly string[], translation: string, selected: string) => [
    { value: any, label: t('assetCatalog.all') },
    ...values.map(value => ({ value, label: t(`${translation}.${value}`) })),
    ...(selected !== any && !values.includes(selected) ? [{ value: selected, label: selected }] : []),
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
      assetType: assetType === any ? undefined : assetType,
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
      {(['from', 'to'] as const).map(field => {
        const raw = filters[field]
        const instant = runSearchInstant(raw)
        return <RunField key={field} name={field} type={raw && !instant ? 'text' : 'datetime-local'} step="1"
          defaultValue={instant ? runWallTime(instant) : raw} label={t(`runGovernance.fields.${field}`, { zone: governanceTimeZone })} />
      })}
      <CatalogSelect label={t('assetCatalog.fields.assetType')} value={assetType}
        onChange={setAssetType} options={withAny(assetTypes, 'assetCatalog.assetType', assetType)} />
      <RunField name="stableId" defaultValue={filters.stableId} label={t('runGovernance.fields.stableId')}
        disabled={assetType === any} pattern={catalogIdentifierPattern} />
      <RunField name="immutableVersionId" defaultValue={filters.immutableVersionId} label={t('runGovernance.fields.version')}
        disabled={assetType === any} pattern={catalogIdentifierPattern} />
      <RunField name="sourceId" defaultValue={filters.sourceId} label={t('runGovernance.sources.id')} pattern={identifierPattern} />
      <CatalogSelect label={t('runGovernance.fields.evidence')} value={evidence}
        onChange={setEvidence} options={withAny(runEvidence, 'runGovernance.evidence', evidence)} />
      <CatalogSelect label={t('runGovernance.fields.state')} value={state}
        onChange={setState} options={withAny(runStates, 'runGovernance.state', state)} />
      <RunField name="actorId" maxLength={128} defaultValue={filters.actorId} label={t('runGovernance.fields.actor')} />
    </div>
    {error && <p role="alert" className="text-sm text-destructive">{t(`runGovernance.errors.${error}`, { zone: governanceTimeZone })}</p>}
    <div className="flex flex-wrap gap-2">
      <Button type="submit">{t('assetCatalog.apply')}</Button>
      <Button type="button" variant="outline" onClick={() => onApply({})}>{t('assetCatalog.reset')}</Button>
    </div>
  </form>
}

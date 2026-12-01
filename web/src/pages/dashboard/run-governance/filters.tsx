import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { assetTypes } from '@/features/asset-catalog/api'
import {
  catalogIdentifierPattern, identifierPattern, runEvidence, runSearchInstant, runStates, type RunFilterSearch,
} from '@/features/run-governance/search'
import { governanceTimeZone, runUtcInstant, runWallTime } from '@/features/run-governance/time'
import { Button } from '@/shared/ui/button'
import { CatalogSelect, catalogSection, sectionTitle } from '../asset-catalog/shared'
import { RunField } from './shared'

const timeFields = ['from', 'to'] as const
const textFields = [
  ['stableId', 'runGovernance.fields.stableId', catalogIdentifierPattern],
  ['immutableVersionId', 'runGovernance.fields.version', catalogIdentifierPattern],
  ['sourceId', 'runGovernance.sources.id', identifierPattern],
  ['actorId', 'runGovernance.fields.actor', undefined],
] as const

export function RunFilterForm({ filters, onApply }: { filters: RunFilterSearch; onApply: (filters: RunFilterSearch) => void }) {
  const { t } = useTranslation()
  const [draft, setDraft] = useState(filters)
  const [timeEdits, setTimeEdits] = useState<Partial<Record<typeof timeFields[number], string>>>({})
  const [periodError, setPeriodError] = useState(false)

  function update(field: keyof RunFilterSearch, value: string | undefined) {
    setDraft(previous => ({ ...previous, [field]: value }))
  }

  function select(field: 'assetType' | 'state' | 'evidence', label: string, values: readonly string[], translation: string) {
    const raw = draft[field]
    const known = values.find(value => value === raw)
    const options = [{ value: 'all', label: t('assetCatalog.all') },
      ...values.map(value => ({ value: 'value:' + value, label: t(`${translation}.${value}`) }))]
    if (raw !== undefined && known === undefined) options.push({ value: 'invalid', label: raw })

    return <CatalogSelect label={label} value={raw === undefined ? 'all' : known ? 'value:' + known : 'invalid'}
      options={options} onChange={value => {
        if (value !== 'invalid') update(field, values.find(option => 'value:' + option === value))
      }} />
  }

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const next = { ...draft }
    for (const field of timeFields) {
      const edited = timeEdits[field]
      if (edited === undefined) continue
      next[field] = edited ? runUtcInstant(edited) : undefined
      if (edited && !next[field]) {
        setPeriodError(true)
        return
      }
    }
    setPeriodError(false)
    onApply(next)
  }

  return <form className={`${catalogSection} grid gap-4`} onSubmit={apply}>
    <h2 className={sectionTitle}>{t('runGovernance.filters')}</h2>
    <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      {timeFields.map(field => {
        const raw = filters[field]
        const instant = runSearchInstant(raw)
        return <RunField key={field} name={field} type={raw && !instant ? 'text' : 'datetime-local'} step="1"
          value={timeEdits[field] ?? (instant ? runWallTime(instant) : raw) ?? ''}
          onChange={event => setTimeEdits(previous => ({ ...previous, [field]: event.target.value }))}
          label={t(`runGovernance.fields.${field}`, { zone: governanceTimeZone })} />
      })}
      {select('assetType', t('assetCatalog.fields.assetType'), assetTypes, 'assetCatalog.assetType')}
      {textFields.map(([field, label, pattern]) =>
        <RunField key={field} name={field} value={draft[field] ?? ''} label={t(label)}
          pattern={pattern} maxLength={128} onChange={event => update(field, event.target.value || undefined)} />)}
      {select('evidence', t('runGovernance.fields.evidence'), runEvidence, 'runGovernance.evidence')}
      {select('state', t('runGovernance.fields.state'), runStates, 'runGovernance.state')}
    </div>
    {periodError && <p role="alert" className="text-sm text-destructive">{t('runGovernance.errors.period', { zone: governanceTimeZone })}</p>}
    <div className="flex flex-wrap gap-2">
      <Button type="submit">{t('assetCatalog.apply')}</Button>
      <Button type="button" variant="outline" onClick={() => onApply({})}>{t('assetCatalog.reset')}</Button>
    </div>
  </form>
}

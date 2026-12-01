import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { useState, type FormEvent } from 'react'
import { useIsMutating, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { ApiError } from '@/api/client'
import { runApi, type FeedbackEntry, type FeedbackOptions, type FeedbackPage, type FeedbackTarget, type VersionRef } from '@/features/run-governance/run-api'
import { Pagination } from '@/shared/components/pagination'
import { Button } from '@/shared/ui/button'
import { CatalogSelect, catalogSection, sectionTitle } from '../asset-catalog/shared'
import { RunField, RunRequestError, RunStatusLoading, formText } from './shared'

const feedbackStates = ['open', 'in_progress', 'resolved'] as const
const ratings = ['1', '2', '3', '4', '5']

export function VersionFeedbackPanel({ actor, version }: { actor: string; version: VersionRef }) {
  const [page, setPage] = useState(0)
  const query = useQuery(runApi.versionFeedback(actor, version, page))
  if (query.isError && query.error instanceof ApiError && query.error.status === 503) return null
  if (query.isError) return <RunRequestError error={query.error} retry={() => void query.refetch()} />
  if (!hasAuthorizedData(query)) return <RunStatusLoading />
  return <FeedbackPanel actor={actor} registry={version.assetRef.registryId} target={{ versionRef: version }}
    page={query.data} onPage={setPage} />
}

export function FeedbackPanel({ actor, registry, target, page, onPage }: {
  actor: string; registry: string; target: FeedbackTarget; page?: FeedbackPage; onPage: (page: number) => void
}) {
  const { t } = useTranslation()
  const { items = [], total = 0, size = 20, page: current = 0 } = page ?? {}
  return <section className={`${catalogSection} space-y-4`} aria-label={t('runGovernance.feedback.title')}>
    <h2 className={sectionTitle}>{t('runGovernance.feedback.title')}</h2>
    {items.length === 0 ? <p className="text-sm text-muted-foreground">{t('runGovernance.feedback.empty')}</p> : (
      <ul className="divide-y">{items.map(item => item.feedbackId && <li key={item.feedbackId} className="py-3">
        <FeedbackItem actor={actor} registry={registry} item={item} />
      </li>)}</ul>
    )}
    {total > size && items.length > 0 && <Pagination page={current} totalPages={Math.ceil(total / size)}
      onPageChange={onPage} mobileCompact />}
    {current > 0 && items.length === 0 && <Button variant="outline" type="button" onClick={() => onPage(0)}>
      {t('assetCatalog.firstPage')}
    </Button>}
    <FeedbackWriter actor={actor} registry={registry} target={target} onCreated={() => onPage(0)} />
  </section>
}

function FeedbackWriter({ actor, registry, target, onCreated }: {
  actor: string; registry: string; target: FeedbackTarget; onCreated: () => void
}) {
  const { t } = useTranslation()
  const query = useQuery(runApi.options(actor, registry, target))
  if (query.isError) {
    if (query.error instanceof ApiError && [403, 404].includes(query.error.status)) return null
    return <RunRequestError error={query.error} retry={() => void query.refetch()} />
  }
  if (!hasAuthorizedData(query)) return <RunStatusLoading />
  if (query.data.length === 0) return <p className="text-sm text-muted-foreground">{t('runGovernance.feedback.noOptions')}</p>
  return <FeedbackForm actor={actor} registry={registry} target={target} options={query.data} onCreated={onCreated} />
}

function FeedbackForm({ actor, registry, target, options, onCreated }: {
  actor: string; registry: string; target: FeedbackTarget; options: FeedbackOptions; onCreated: () => void
}) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const [choice, setChoice] = useState('')
  const [rating, setRating] = useState('none')
  const mutationKey = [...runApi.scope(actor, registry), 'create-feedback', target]
  const filter = { mutationKey, exact: true }
  const pending = useIsMutating(filter) > 0
  const submit = useMutation({
    mutationKey,
    mutationFn: runApi.createFeedback,
    meta: { skipGlobalErrorHandler: true },
    onSuccess: async () => {
      setChoice('')
      setRating('none')
      onCreated()
      await client.invalidateQueries({ queryKey: runApi.scope(actor, registry) })
    },
  })

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const item = options.find(({ category, summary }) => JSON.stringify([category, summary]) === choice)
    if (!item?.category || !item.summary || client.isMutating(filter)) return
    submit.mutate({ target, category: item.category, summary: item.summary, rating: rating === 'none' ? undefined : Number(rating) })
  }

  return <form onSubmit={create} className="space-y-3 border-t pt-4">
    <h3 className="text-sm font-semibold">{t('runGovernance.feedback.create')}</h3>
    <div className="grid gap-3 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
      <CatalogSelect label={t('runGovernance.feedback.summary')} value={choice} onChange={setChoice} required
        placeholder={t('assetCatalog.select')} disabled={pending}
        options={options.flatMap(item => item.category && item.summary ? [{
          value: JSON.stringify([item.category, item.summary]),
          label: `${t(`runGovernance.feedback.category.${item.category}`)} · ${item.summary}`,
        }] : [])} />
      <CatalogSelect label={t('runGovernance.feedback.rating')} value={rating} onChange={setRating}
        disabled={pending} options={[{ value: 'none', label: t('runGovernance.na') },
          ...ratings.map(value => ({ value, label: value }))]} />
    </div>
    <Button type="submit" disabled={!choice || pending}>{t('runGovernance.feedback.create')}</Button>
    {submit.isError && <RunRequestError error={submit.error} />}
    {submit.isSuccess && <p role="status" className="text-sm">{t('runGovernance.feedback.saved')}</p>}
  </form>
}

function FeedbackItem({ actor, registry, item }: { actor: string; registry: string; item: FeedbackEntry }) {
  const { t } = useTranslation()
  return <div className="space-y-2 text-sm">
    <p className="break-words font-medium">{item.summary}</p>
    <div className="flex flex-wrap gap-x-4 gap-y-1 text-muted-foreground">
      {item.category && <span>{t(`runGovernance.feedback.category.${item.category}`)}</span>}
      {item.status && <span>{t(`runGovernance.feedback.status.${item.status}`)}</span>}
      {item.rating != null && <span>{t('runGovernance.feedback.ratingValue', { rating: item.rating })}</span>}
      {item.assigneeId && <span className="break-all">{t('runGovernance.feedback.assigneeValue', { actor: item.assigneeId })}</span>}
    </div>
    {item.assigneeId === actor && item.status && item.feedbackId && item.revision != null &&
      <FeedbackResolution key={item.revision} actor={actor} registry={registry} item={item}
        id={item.feedbackId} status={item.status} revision={item.revision} />}
  </div>
}

function FeedbackResolution({ actor, registry, item, id, status, revision }: {
  actor: string; registry: string; item: FeedbackEntry; id: string; status: typeof feedbackStates[number]; revision: number
}) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const [choice, setChoice] = useState<string>(status)
  const transitions = feedbackStates.slice(feedbackStates.indexOf(status))
  const mutationKey = [...runApi.scope(actor, registry), 'update-feedback', id, revision]
  const filter = { mutationKey, exact: true }
  const pending = useIsMutating(filter) > 0
  const save = useMutation({
    mutationKey,
    mutationFn: ({ assigneeId, next }: { assigneeId?: string; next?: typeof feedbackStates[number] }) =>
      runApi.updateFeedback(id, { expectedRevision: revision, status: next, assigneeId }),
    meta: { skipGlobalErrorHandler: true },
    onSuccess: () => client.invalidateQueries({ queryKey: runApi.scope(actor, registry) }),
  })

  function resolve(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (client.isMutating(filter)) return
    const assigneeId = formText(new FormData(event.currentTarget), 'assignee')
    const next = transitions.find(current => current === choice && current !== status)
    const replacement = assigneeId && assigneeId !== item.assigneeId ? assigneeId : undefined
    if (next || replacement) save.mutate({ next, assigneeId: replacement })
  }

  return <form onSubmit={resolve} className="flex flex-wrap items-end gap-3">
    <CatalogSelect label={t('runGovernance.feedback.statusLabel')} value={choice} onChange={setChoice}
      options={transitions.map(value => ({ value, label: t(`runGovernance.feedback.status.${value}`) }))} />
    <RunField name="assignee" maxLength={128} label={t('runGovernance.feedback.reassign')} />
    <Button type="submit" size="sm" variant="outline" disabled={pending}>{t('runGovernance.feedback.update')}</Button>
    {save.isError && <RunRequestError error={save.error} />}
  </form>
}

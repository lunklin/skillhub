import { useState } from 'react'
import { Link } from '@tanstack/react-router'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { buildApiUrl, fetchJson, fetchText, WEB_API_PREFIX } from '@/api/client'
import type { SkillFile, SkillVersionDetail } from '@/api/types'
import { APP_SHELL_PAGE_CLASS_NAME } from '@/app/page-shell-style'
import { useAuth } from '@/features/auth/use-auth'
import { isSafeAuthReturnTo } from '@/shared/lib/auth-route'
import { buttonVariants } from '@/shared/ui/button'
import { FilePreviewDialog } from './file-preview-dialog'
import { FileTree } from './file-tree'
import type { FileTreeNode } from './file-tree-builder'
import { canPreviewFile } from './file-type-utils'

interface PinnedSkillVersionViewProps {
  namespace: string
  slug: string
  version?: string
  skillVersionId: number
  returnTo?: string
}

export function PinnedSkillVersionView({ namespace, slug, version, skillVersionId, returnTo }: PinnedSkillVersionViewProps) {
  const { t } = useTranslation()
  const { user, isLoading: sessionLoading } = useAuth()
  const [node, setNode] = useState<FileTreeNode | null>(null)
  const backTo = isSafeAuthReturnTo(returnTo)
    && (returnTo.startsWith('/suite/') || returnTo.startsWith('/dashboard/suites/'))
    ? returnTo
    : '/search'
  const cleanNamespace = namespace.startsWith('@') ? namespace.slice(1) : namespace
  const base = `${WEB_API_PREFIX}/skills/${encodeURIComponent(cleanNamespace)}/${encodeURIComponent(slug)}/versions/${encodeURIComponent(version ?? '')}`
  const pin = `skillVersionId=${skillVersionId}`
  const queryKey = ['skills', 'pinned-version', user?.userId ?? null, cleanNamespace, slug, version, skillVersionId]
  const enabled = !sessionLoading && Boolean(version) && skillVersionId > 0
  const detail = useQuery({
    queryKey: [...queryKey, 'detail'],
    queryFn: ({ signal }) => fetchJson<SkillVersionDetail>(`${base}?${pin}`, { signal }),
    enabled,
    retry: false,
    staleTime: 0,
    refetchOnMount: 'always',
  })
  const checkingAccess = enabled && !detail.isFetchedAfterMount
    && (detail.isPending || detail.isFetching)
  const canBrowse = enabled && !checkingAccess && !detail.isError && detail.data?.id === skillVersionId
  const files = useQuery({
    queryKey: [...queryKey, 'files'],
    queryFn: ({ signal }) => fetchJson<SkillFile[]>(`${base}/files?${pin}`, { signal }),
    enabled: canBrowse,
    retry: false,
    staleTime: 0,
  })
  const fileUrl = node ? `${base}/file?${pin}&path=${encodeURIComponent(node.path)}` : null
  const preview = useQuery({
    queryKey: [...queryKey, 'file', node?.path],
    queryFn: ({ signal }) => fetchText(fileUrl!, { signal }),
    enabled: canBrowse && Boolean(node && canPreviewFile(node.name, node.file?.fileSize ?? 0).canPreview),
    retry: false,
    staleTime: 0,
  })
  const downloadFile = () => {
    if (!node || !fileUrl) return
    const link = document.createElement('a')
    link.href = buildApiUrl(fileUrl)
    link.download = node.name
    document.body.appendChild(link)
    link.click()
    link.remove()
  }

  return (
    <div className={`${APP_SHELL_PAGE_CLASS_NAME} space-y-5`}>
      <Link className={buttonVariants({ variant: 'ghost' })} to={backTo}>
        {t('skillDetail.back')}
      </Link>
      <header className="space-y-2">
        <h1 className="break-all font-heading text-2xl font-bold">@{cleanNamespace}/{slug}</h1>
        {version && <p className="text-sm text-muted-foreground">{t('skillDetail.viewingVersion', { version })}</p>}
      </header>
      {sessionLoading || checkingAccess ? (
        <p role="status">{t('skillDetail.versionLoading')}</p>
      ) : !canBrowse ? (
        <p className="text-destructive" role="alert">{t('skillDetail.versionUnavailable', { version: version ?? '' })}</p>
      ) : (
        <>
          <a className={buttonVariants()} href={buildApiUrl(`${base}/download?${pin}`)} download>
            {t('skillDetail.download')}
          </a>
          {files.isPending || files.isFetching ? (
            <p role="status">{t('skillDetail.versionLoading')}</p>
          ) : files.isError ? (
            <p className="text-destructive" role="alert">{t('skillDetail.versionLoadError')}</p>
          ) : (
            <FileTree files={files.data} onFileClick={setNode} />
          )}
          <FilePreviewDialog
            open={node !== null}
            onOpenChange={open => { if (!open) setNode(null) }}
            node={node}
            content={preview.isError || preview.isFetching ? null : preview.data ?? null}
            isLoading={preview.isFetching}
            error={preview.error}
            onDownload={downloadFile}
          />
        </>
      )}
    </div>
  )
}

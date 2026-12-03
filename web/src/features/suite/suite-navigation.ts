import { defaultStringifySearch } from '@tanstack/react-router'

type SuiteMemberTab = 'members' | 'versions'

export function buildSuiteReturnTo(namespace: string, slug: string, version: string, tab?: SuiteMemberTab) {
  const prefix = tab ? '/dashboard/suites' : '/suite'
  const path = `${prefix}/${encodeURIComponent(namespace)}/${encodeURIComponent(slug)}`
  return path + defaultStringifySearch({ version, tab })
}

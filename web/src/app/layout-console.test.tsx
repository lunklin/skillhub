/** @vitest-environment jsdom */
import type { ReactNode } from 'react'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import type { SitePresentationSettings } from '@/api/site-presentation'
import { defaultSitePresentation } from '@/shared/hooks/use-site-presentation'
import { PRESENTATION_CONTENT } from '@/shared/lib/presentation-content'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

let presentationSettings: SitePresentationSettings | undefined
let pathname = '/dashboard'
let resolvedPathname = '/dashboard'
let roles: string[] = []
let canChangePassword = false
let catalogAvailable = false
let namespaceRole: 'OWNER' | 'ADMIN' | 'MEMBER' | undefined

vi.mock('@tanstack/react-router', () => ({
  Outlet: () => <div data-testid="outlet">page-content</div>,
  Link: ({ children, to, ...props }: { children: ReactNode; to: string }) => <a href={to} {...props}>{children}</a>,
  useRouterState: () => ({ pathname, resolvedPathname }),
}))
vi.mock('react-i18next', async () => ({
  ...await vi.importActual<typeof import('react-i18next')>('react-i18next'),
  useTranslation: () => ({ t: (key: string) => key, i18n: { language: 'en', resolvedLanguage: 'en' } }),
}))
vi.mock('@/shared/hooks/use-site-presentation', async (original) => {
  const actual = await original<typeof import('@/shared/hooks/use-site-presentation')>()
  return { ...actual, useSitePresentation: () => ({ settings: presentationSettings ?? actual.defaultSitePresentation() }) }
})
vi.mock('@/shared/hooks/use-namespace-queries', () => ({ useMyNamespaces: () => ({ data: namespaceRole ? [{ type: 'TEAM', currentUserRole: namespaceRole, status: 'ACTIVE', slug: 'design' }] : [] }) }))
vi.mock('@/features/asset-catalog/api', () => ({
  useCatalogCapabilities: () => catalogAvailable
    ? { isSuccess: true, data: { registryId: 'catalog-demo' } }
    : { isSuccess: false },
}))
vi.mock('@/features/auth/use-auth', () => ({ useAuth: () => ({ user: { userId: 'test-reader', displayName: 'Reader', platformRoles: roles, canChangePassword }, isLoading: false }) }))
vi.mock('@/shared/components/language-switcher', () => ({ LanguageSwitcher: () => null }))
vi.mock('@/shared/components/theme-toggle', () => ({ ThemeToggle: () => null }))
vi.mock('@/shared/components/user-menu', () => ({ UserMenu: () => null }))
vi.mock('@/features/notification/notification-bell', () => ({ NotificationBell: () => null }))

import { APP_FRAME_CLASS_NAME } from '@/shared/lib/layout-frame'
import { Layout } from './layout'

beforeEach(() => { presentationSettings = undefined; pathname = '/dashboard'; resolvedPathname = pathname; roles = []; canChangePassword = false; namespaceRole = undefined; catalogAvailable = false })
afterEach(cleanup)

describe('shared console layout composition', () => {
  it('shows the verified company identity and retains legal links when optional groups are hidden', () => {
    render(<Layout />)
    const brand = within(screen.getByRole('banner')).getByRole('link', { name: 'Cheery SkillHub 長霖能力中心' })
    expect(brand.getAttribute('href')).toBe('/')
    const headerLogo = brand.querySelector('img')
    expect(headerLogo?.getAttribute('src')).toBe('/brand/cheery-logo.png')
    expect(headerLogo?.className).toContain('min-[1440px]:w-[17rem]')
    expect(within(brand).getByText('長霖能力中心').getAttribute('lang')).toBe('zh-Hant')
    const footer = screen.getByRole('contentinfo')
    expect(within(footer).getByRole('img', { name: 'footer.companyLogoAlt' }).getAttribute('src')).toBe('/brand/cheery-logo.png')
    expect(within(footer).getByText('footer.companyName')).toBeTruthy()
    expect(within(footer).queryByText(PRESENTATION_CONTENT.footer.resourcesTitle)).toBeNull()
    expect(within(footer).getByRole('link', { name: 'footer.marketplace' }).getAttribute('href')).toBe('/search')
    expect(within(footer).queryByRole('link', { name: 'footer.license' })).toBeNull()
    expect(within(footer).getByRole('link', { name: 'footer.privacy' }).getAttribute('href')).toBe('/privacy')
    expect(within(footer).getByRole('link', { name: 'footer.terms' }).getAttribute('href')).toBe('/terms')
    expect(within(footer).getByRole('link', { name: 'operationGuide.title' }).getAttribute('href')).toBe('/operation-guide')
    expect(within(footer).getByRole('link', { name: 'siteReleaseNotes.title' }).getAttribute('href')).toBe('/release-notes')
  })

  it('ignores retired footer settings and retains custom help and legal links', () => {
    presentationSettings = defaultSitePresentation()
    presentationSettings.sections.footer.items = { developers: true, project: true, resources: true }
    for (const slot of Object.keys(PRESENTATION_CONTENT.footer)) presentationSettings.sections.footer.texts[slot] = { en: `footer-${slot}` }
    presentationSettings.links.repository = 'https://team.example/source'
    presentationSettings.links.license = 'https://team.example/license'
    presentationSettings.links.documentation = 'https://team.example/docs'
    const view = render(<Layout />)
    const footer = screen.getByRole('contentinfo')
    for (const slot of Object.keys(PRESENTATION_CONTENT.footer)) expect(footer.textContent).toContain(`footer-${slot}`)
    expect(within(footer).getByRole('link', { name: 'footer-documentationLabel' }).getAttribute('href')).toBe('https://team.example/docs')
    expect(footer.querySelector('a[href="https://team.example/source"], a[href="https://team.example/license"]')).toBeNull()
    expect(within(footer).getByRole('link', { name: 'siteReleaseNotes.title' }).getAttribute('href')).toBe('/release-notes')
    presentationSettings = { ...presentationSettings, sections: { ...presentationSettings.sections, footer: { ...presentationSettings.sections.footer, items: { developers: false, project: false, resources: false } } } }
    view.rerender(<Layout />)
    expect(within(footer).queryByText('footer-developersTitle')).toBeNull()
    expect(footer.querySelector('a[href="https://team.example/license"]')).toBeNull()
    expect(within(footer).getByRole('link', { name: 'footer-privacyLabel' })).toBeTruthy()
    expect(within(footer).getAllByRole('link', { name: 'footer-termsLabel' })).toHaveLength(1)
    expect(within(footer).getByRole('link', { name: 'siteReleaseNotes.title' }).getAttribute('href')).toBe('/release-notes')
    expect(footer.querySelector('.md\\:grid-cols-2')).toBeTruthy()
    presentationSettings.sections.footer.enabled = false
    view.rerender(<Layout />)
    expect(screen.queryByRole('contentinfo')).toBeNull()
    expect(screen.queryByRole('link', { name: 'operationGuide.title' })).toBeNull()
    expect(screen.queryByRole('link', { name: 'siteReleaseNotes.title' })).toBeNull()
  })

  it.each(['/dashboard', '/dashboard/skills', '/dashboard/tokens', '/settings/profile'])('renders exactly one sidebar beside the content on %s', (path) => {
    pathname = path
    resolvedPathname = path
    render(<Layout />)
    expect(screen.getAllByRole('complementary')).toHaveLength(1)
    expect(within(screen.getByRole('complementary')).queryByTestId('outlet')).toBeNull()
    expect(screen.getByRole('main').contains(screen.getByTestId('outlet'))).toBe(true)
  })

  it.each(['/dashboard/publish', '/search', '/login', '/space/team/skill'])('does not add console navigation to %s', (path) => {
    pathname = path
    resolvedPathname = path
    render(<Layout />)
    expect(screen.queryByRole('complementary')).toBeNull()
  })

  it.each(['/search', '/github', '/suites', '/settings/profile', '/dashboard/reviews/42', '/dashboard/publish'])('aligns the header, main frame and footer on %s', (path) => {
    pathname = path
    resolvedPathname = path
    render(<Layout />)
    for (const frame of [
      screen.getByRole('banner').firstElementChild,
      screen.getByRole('main').firstElementChild,
      screen.getByRole('contentinfo').firstElementChild,
    ]) {
      for (const token of APP_FRAME_CLASS_NAME.split(' ')) {
        expect(frame?.classList.contains(token)).toBe(true)
      }
    }
    expect(screen.getByRole('banner').classList.contains('max-w-[1440px]')).toBe(false)
  })

  it('keeps global navigation collapsible on intermediate screens without changing the console breakpoint', () => {
    render(<Layout />)
    const header = screen.getByRole('banner')
    const desktopNavigation = within(header).getByRole('navigation')
    const toggle = within(header).getByRole('button', { name: 'layout.openNavigation' })
    expect(desktopNavigation.classList.contains('xl:flex')).toBe(true)
    expect(desktopNavigation.classList.contains('lg:flex')).toBe(false)
    expect(toggle.classList.contains('xl:hidden')).toBe(true)
    fireEvent.click(toggle)
    const expandedNavigation = screen.getAllByRole('navigation')
      .find(navigation => navigation.parentElement?.classList.contains('sticky'))
    expect(expandedNavigation?.parentElement?.classList.contains('xl:hidden')).toBe(true)
    expect(screen.getByRole('complementary').classList.contains('lg:w-56')).toBe(true)
  })

  it('preserves mobile navigation and frames the expanded menu consistently', () => {
    render(<Layout />)
    const toggle = screen.getByRole('button', { name: 'layout.openNavigation' })
    fireEvent.click(toggle)
    expect(toggle.getAttribute('aria-expanded')).toBe('true')
    const mobileLink = screen.getAllByRole('link', { name: 'nav.marketplace' })
      .find(link => link.parentElement?.classList.contains('flex-col'))
    expect(mobileLink).toBeTruthy()
    for (const token of APP_FRAME_CLASS_NAME.split(' ')) {
      expect(mobileLink?.parentElement?.classList.contains(token)).toBe(true)
    }
    // Routing is mocked here; exercise the menu callback without jsdom document navigation.
    mobileLink!.addEventListener('click', event => event.preventDefault(), { once: true })
    fireEvent.click(mobileLink!)
    expect(toggle.getAttribute('aria-expanded')).toBe('false')
  })

  it('retains role and account-capability filtering in the centralized sidebar', () => {
    const view = render(<Layout />)
    const sidebar = screen.getByRole('complementary')
    expect(within(sidebar).queryByText('sidebar.governance')).toBeNull()
    expect(within(sidebar).queryByText('sidebar.githubSync')).toBeNull()
    expect(within(sidebar).queryByText('sidebar.security')).toBeNull()
    roles = ['SKILL_ADMIN']
    canChangePassword = true
    view.rerender(<Layout />)
    expect(within(sidebar).getByText('sidebar.governance')).toBeTruthy()
    expect(within(sidebar).queryByText('sidebar.githubSync')).toBeNull()
    expect(within(sidebar).getByText('sidebar.security')).toBeTruthy()
    roles = ['SUPER_ADMIN']
    view.rerender(<Layout />)
    expect(within(sidebar).getByText('sidebar.githubSync')).toBeTruthy()
  })

  it('shows the asset catalog entry only when the session can access it', () => {
    const view = render(<Layout />)
    const sidebar = within(screen.getByRole('complementary'))
    expect(sidebar.queryByRole('link', { name: 'assetCatalog.title' })).toBeNull()
    catalogAvailable = true
    view.rerender(<Layout />)
    expect(sidebar.getByRole('link', { name: 'assetCatalog.title' }).getAttribute('href')).toBe('/dashboard/assets')
  })

  it('shows the unified review entry only for authorized namespace managers', () => {
    const view = render(<Layout />)
    const sidebar = screen.getByRole('complementary')
    expect(within(sidebar).queryByRole('link', { name: 'reviewCenter.title' })).toBeNull()
    namespaceRole = 'OWNER'
    view.rerender(<Layout />)
    expect(within(sidebar).getByRole('link', { name: 'reviewCenter.title' }).getAttribute('href')).toBe('/dashboard/reviews')
    namespaceRole = 'MEMBER'
    view.rerender(<Layout />)
    expect(within(sidebar).queryByRole('link', { name: 'reviewCenter.title' })).toBeNull()
  })

  it('keeps a single frame while settings-to-dashboard navigation resolves', () => {
    pathname = '/dashboard/skills'
    resolvedPathname = '/settings/profile'
    const view = render(<Layout />)
    const main = screen.getByRole('main')
    expect(main.firstElementChild?.classList.contains('max-w-[1440px]')).toBe(true)
    expect(within(screen.getByRole('complementary')).getByRole('link', { name: 'sidebar.profile' }).classList.contains('bg-accent')).toBe(true)
    resolvedPathname = pathname
    view.rerender(<Layout />)
    expect(main.firstElementChild?.classList.contains('max-w-[1440px]')).toBe(true)
    expect(screen.getAllByRole('complementary')).toHaveLength(1)
  })

  it('keeps the previous console shell while navigation to standalone publish is pending', () => {
    pathname = '/dashboard/publish'
    resolvedPathname = '/dashboard'
    render(<Layout />)
    expect(screen.getAllByRole('complementary')).toHaveLength(1)
  })
})

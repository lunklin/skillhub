import { defineConfig } from 'vitepress'

export default defineConfig({
  title: 'SkillHub',
  description: 'Enterprise Self-hosted Agent Skill Registry',
  base: '/skillhub/',
  ignoreDeadLinks: [/^http:\/\/localhost/],

  transformHead({ pageData, title, description }) {
    if (pageData.relativePath === '404.md') return
    const locale = pageData.relativePath.startsWith('en/') ? 'en_US' : 'zh_CN'
    const type = pageData.frontmatter.layout === 'home' ? 'website' : 'article'
    return [
      ['meta', { property: 'og:title', content: title }],
      ['meta', { property: 'og:description', content: description }],
      ['meta', { property: 'og:locale', content: locale }],
      ['meta', { property: 'og:type', content: type }],
    ]
  },
  vite: {
    build: {
      target: 'es2020',
    },
  },

  // Define root locale for redirect
  locales: {
    root: {
      label: '中文',
      lang: 'zh-CN',
      description: '企业级自托管 Agent Skill 注册中心',
      themeConfig: {
        langMenuLabel: '语言',
        returnToTopLabel: '返回顶部',
        sidebarMenuLabel: '文档目录',
        nav: [
          { text: '首页', link: '/' },
          { text: '快速开始', link: '/quickstart' },
          { text: '文档导航', link: '/guide/' },
          { text: '开源周报', link: 'https://iflytek.github.io/skillhub/weekly/' },
          { text: '常见问题', link: '/faq' },
        ],
        sidebar: [
          {
            text: '开始使用',
            items: [
              { text: '文档导航', link: '/guide/' },
              { text: '项目简介', link: '/introduction' },
              { text: '快速开始', link: '/quickstart' },
              { text: '账号与访问令牌', link: '/guide/account-access' },
              { text: '常见问题', link: '/faq' },
            ],
          },
          {
            text: '共用概念',
            items: [
              { text: '注册中心的资源与版本', link: '/guide/registry-concepts' },
              { text: '权限与可见范围', link: '/guide/access-and-visibility' },
              { text: '技能与审核状态', link: '/guide/resource-states' },
            ],
          },
          {
            text: '使用技能',
            items: [
              { text: '搜索与安装技能', link: '/guide/skill-discovery' },
              { text: '本地 Spark 证据提取实践', link: '/guide/source-grounded-extraction' },
              { text: '管理技能套装', link: '/guide/skill-suites' },
              { text: 'CLI 使用参考', link: '/guide/cli' },
              { text: '收藏、评分与通知', link: '/guide/social' },
            ],
          },
          {
            text: '创作与发布',
            collapsed: false,
            items: [
              { text: '从发布到安装', link: '/guide/release-and-install' },
              { text: '发布与更新技能', link: '/guide/skill-publish' },
              { text: 'Bundle 导入', link: '/guide/suite-bundle' },
            ],
          },
          {
            text: '团队与治理',
            collapsed: false,
            items: [
              { text: '管理命名空间', link: '/guide/namespace' },
              { text: '企业登录接入', link: '/guide/enterprise-login' },
              { text: '审核技能与套装', link: '/guide/review' },
              { text: '团队内自动发布', link: '/guide/team-auto-publication' },
              { text: '安全扫描与报告', link: '/guide/scanner' },
              { text: '技能头像与审核', link: '/guide/skill-avatars' },
            ],
          },
          {
            text: '部署与运维',
            collapsed: false,
            items: [
              { text: '选择部署方式', link: '/guide/deployment-options' },
              { text: 'Docker 部署', link: '/guide/deployment' },
              { text: 'Kubernetes 部署', link: '/guide/kubernetes' },
              { text: '部署排查', link: '/guide/troubleshooting' },
              {
                text: '前端动作统计',
                link: '/guide/frontend-analytics',
                items: [
                  { text: '统计接入操作', link: '/guide/frontend-analytics-guide' },
                  { text: '统计接口与隐私契约', link: '/guide/frontend-analytics-reference' },
                ],
              },
              { text: '首页精选与专题', link: '/guide/homepage-recommendations' },
              { text: '配置头像机器审核服务', link: '/guide/avatar-moderation-configuration' },
            ],
          },
          {
            text: '开发与集成',
            collapsed: false,
            items: [
              { text: 'Runtime 集成参考', link: '/guide/runtime-integration' },
              { text: '接口参考', link: '/guide/api-reference' },
              { text: '源码开发手册', link: 'https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md' },
            ],
          },
        ],
        outline: { label: '页面导航', level: [2, 3] },
        lastUpdated: { text: '最后更新' },
        docFooter: { prev: '上一页', next: '下一页' },
        footer: { message: '版权所有 © 科大讯飞股份有限公司' },
      },
    },
    en: {
      label: 'English',
      lang: 'en',
      link: '/en/',
      description: 'Enterprise Self-hosted Agent Skill Registry',
      themeConfig: {
        nav: [
          { text: 'Home', link: '/en/' },
          { text: 'Quick Start', link: '/en/quickstart' },
          { text: 'Guides', link: '/en/guide/' },
          { text: 'Weekly Reports', link: 'https://iflytek.github.io/skillhub/weekly/' },
          { text: 'FAQ', link: '/en/faq' },
        ],
        sidebar: [
          {
            text: 'Start',
            items: [
              { text: 'Documentation map', link: '/en/guide/' },
              { text: 'Introduction', link: '/en/introduction' },
              { text: 'Quick start', link: '/en/quickstart' },
              { text: 'Accounts and access tokens', link: '/en/guide/account-access' },
              { text: 'FAQ', link: '/en/faq' },
            ],
          },
          {
            text: 'Core concepts',
            items: [
              { text: 'Registry resources and versions', link: '/en/guide/registry-concepts' },
              { text: 'Permissions and visibility', link: '/en/guide/access-and-visibility' },
              { text: 'Skill and review states', link: '/en/guide/resource-states' },
            ],
          },
          {
            text: 'Use skills',
            items: [
              { text: 'Find and install skills', link: '/en/guide/skill-discovery' },
              { text: 'Source-grounded extraction with local Spark', link: '/en/guide/source-grounded-extraction' },
              { text: 'Manage skill suites', link: '/en/guide/skill-suites' },
              { text: 'CLI reference', link: '/en/guide/cli' },
              { text: 'Stars, ratings and notifications', link: '/en/guide/social' },
            ],
          },
          {
            text: 'Author skills',
            collapsed: false,
            items: [
              { text: 'Publish and install a version', link: '/en/guide/release-and-install' },
              { text: 'Publish and update skills', link: '/en/guide/skill-publish' },
              { text: 'Import a bundle', link: '/en/guide/suite-bundle' },
            ],
          },
          {
            text: 'Team governance',
            collapsed: false,
            items: [
              { text: 'Manage namespaces', link: '/en/guide/namespace' },
              { text: 'Enterprise sign-in', link: '/en/guide/enterprise-login' },
              { text: 'Review submissions', link: '/en/guide/review' },
              { text: 'Team-only automatic publication', link: '/en/guide/team-auto-publication' },
              { text: 'Configure scanning', link: '/en/guide/scanner' },
              { text: 'Skill avatars and moderation', link: '/en/guide/skill-avatars' },
            ],
          },
          {
            text: 'Deploy and operate',
            collapsed: false,
            items: [
              { text: 'Choose a deployment method', link: '/en/guide/deployment-options' },
              { text: 'Deploy with Docker', link: '/en/guide/deployment' },
              { text: 'Deploy on Kubernetes', link: '/en/guide/kubernetes' },
              { text: 'Deployment troubleshooting', link: '/en/guide/troubleshooting' },
              {
                text: 'Frontend analytics',
                link: '/en/guide/frontend-analytics',
                items: [
                  { text: 'Analytics setup', link: '/en/guide/frontend-analytics-guide' },
                  { text: 'Analytics API and privacy', link: '/en/guide/frontend-analytics-reference' },
                ],
              },
              { text: 'Homepage picks and collections', link: '/en/guide/homepage-recommendations' },
              { text: 'Configure avatar machine moderation', link: '/en/guide/avatar-moderation-configuration' },
            ],
          },
          {
            text: 'Develop and integrate',
            collapsed: false,
            items: [
              { text: 'Integrate a runtime', link: '/en/guide/runtime-integration' },
              { text: 'API reference', link: '/en/guide/api-reference' },
              { text: 'Development handbook', link: 'https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md' },
            ],
          },
        ],
        outline: { label: 'On this page', level: [2, 3] },
        lastUpdated: { text: 'Last updated' },
        docFooter: { prev: 'Previous', next: 'Next' },
        footer: { message: 'Copyright © iFlytek Co., Ltd.' },
      },
    },
  },

  themeConfig: {
    socialLinks: [
      { icon: 'github', link: 'https://github.com/iflytek/skillhub' },
    ],

    search: {
      provider: 'local',
      options: {
        locales: {
          root: {
            translations: {
              button: { buttonText: '搜索文档' },
              modal: {
                noResultsText: '未找到结果',
                resetButtonTitle: '清除搜索',
                footer: { selectText: '选择', navigateText: '切换' },
              },
            },
          },
        },
      },
    },
  },
})

---
description: "自托管 Agent 技能注册中心的文档入口，涵盖查找安装、版本发布、团队审核和部署。"
title: SkillHub 文档
titleTemplate: false
layout: home

hero:
  name: SkillHub
  text: 企业级 Agent Skill 注册中心
  tagline: 查找、发布和管理团队的技能及版本
  image:
    src: /diagrams/cover.png
    alt: SkillHub
  actions:
    - theme: brand
      text: 快速开始
      link: /quickstart
    - theme: alt
      text: 文档导航
      link: /guide/
    - theme: alt
      text: GitHub
      link: https://github.com/iflytek/skillhub

features:
  - icon: 🚀
    title: Skill 发布与版本管理
    details: 上传技能包，审核后发布指定版本，使用标签定位发布版本
    link: /guide/skill-publish
  - icon: 🔍
    title: Skill 搜索与发现
    details: 按关键词与命名空间筛选有权访问的技能
    link: /guide/skill-discovery
  - icon: 👥
    title: 命名空间与团队管理
    details: 基于命名空间的 RBAC 权限体系，Owner/Admin/Member 三级角色
    link: /guide/namespace
  - icon: ✅
    title: 审核与治理
    details: 核对技能与套装申请，处理审核和举报
    link: /guide/review
  - icon: ⭐
    title: 用户交互与社交
    details: 收藏、评价技能，并接收审核等有关通知
    link: /guide/social
  - icon: 🛡️
    title: 安全扫描
    details: 查看所选版本的扫描结果与发现项
    link: /guide/scanner
  - icon: 🏢
    title: 企业级自托管
    details: 选择 Docker Compose、Kustomize 或 Helm
    link: /guide/deployment-options
---

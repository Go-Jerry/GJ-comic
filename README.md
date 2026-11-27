# GJ comic

安卓漫画阅读器 · 多图源接入 · 双页模式 · 章节正倒序 · 断点续传下载 · 本地/云端备份

## 特性

- **多图源接入**：可切换多个漫画来源，统一阅读体验
- **阅读模式**：单页 / 双页模式切换，章节正序与倒序浏览
- **离线下载**：整章下载，支持断点续传与失败重试
- **备份恢复**：书架与阅读进度支持本地备份、云端备份
- **在线更新**：基于 GitHub Releases 自动检查更新（默认间隔 6 小时）与手动检查，支持应用内下载安装

## 环境要求

| 项目 | 版本 |
| --- | --- |
| minSdk | 26（Android 8.0） |
| targetSdk / compileSdk | 35 |
| JDK | 17 及以上 |
| Gradle | 8.9 |
| 包名 | `com.gcomic.app` |

## 构建

1. 在项目根目录创建 `local.properties`，写入 SDK 路径：

   ```properties
   sdk.dir=C:\\Android\\Sdk
   ```

2. 如需使用「检查更新」功能，在同一文件中追加 GitHub Personal Access Token（仅需 `repo` 权限的只读访问即可；留空则退化为未认证请求，限额较低）：

   ```properties
   GITHUB_TOKEN=
   ```

   Token 由构建期注入 `BuildConfig.GITHUB_TOKEN`，**不会**写入源码，`local.properties` 已被 `.gitignore` 排除。

3. 编译安装包：

   ```bash
   gradle :app:assembleRelease
   ```

## 版本

当前版本 `2.5.10`（versionCode `144`）。历史安装包与更新日志见 Releases 页面。

## 免责声明

本项目仅供个人学习与技术研究使用，不提供、不分发任何漫画内容，所有内容版权归原作者及原出版方所有。请勿将本项目用于商业用途。

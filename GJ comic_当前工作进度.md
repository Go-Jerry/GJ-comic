---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: ac3ebe67ffe8a8064708131455fb4978_7b9a6836e80b11f1961f525400f8a581
    ReservedCode1: qCiI+K4D7BEE2EvaxrVaR36SX4wPlXXjpkrRyuZUT5+ekrmJBih2JiMmsVcEhwYJSp+M272oAyGrsRwjQgUA7wF3Aeja1drU6syI0e9AxTaARhR+zzGqULn8FI1PG0RzoqfSyZaDPEh+EzUS8Ts6X5Dq5w748dXhEU59FJHnJCvZ06pvrivH1CSN4fU=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: ac3ebe67ffe8a8064708131455fb4978_7b9a6836e80b11f1961f525400f8a581
    ReservedCode2: qCiI+K4D7BEE2EvaxrVaR36SX4wPlXXjpkrRyuZUT5+ekrmJBih2JiMmsVcEhwYJSp+M272oAyGrsRwjQgUA7wF3Aeja1drU6syI0e9AxTaARhR+zzGqULn8FI1PG0RzoqfSyZaDPEh+EzUS8Ts6X5Dq5w748dXhEU59FJHnJCvZ06pvrivH1CSN4fU=
---

# GJ comic 当前工作进度（截至 2026-11-24）

包名 `com.gcomic.app`｜项目根 `C:\GJ comic`｜无 git 仓库｜同密钥覆盖安装
当前版本 **2.2.1（versionCode 121）**

## 一、环境与构建

| 项目 | 值 |
|---|---|
| 构建命令 | `& 'C:\Android\gradle-8.9\bin\gradle.bat' assembleRelease`（在 `C:\GJ comic` 下） |
| 产物目录 | `C:\GJ comic\release` |
| adb | `C:\Android\Sdk\platform-tools\adb.exe`（不在 PATH，需全路径） |
| 真机 | 三星 Galaxy Z Fold5 SM-F9460，Android 16，IP 192.168.31.185，无线调试端口 44775 |
| 模拟器 | 无线/本机模拟器可用，UI 回归用 |

> adb 调用须用 `Start-Process` + Redirect + `WaitForExit` 限时，避免卡死。本机 libusb USB 枚举失效，只能用无线调试。

## 二、版本进展（本轮会话）

| 版本 | 内容 |
|---|---|
| 2.1.18 | 模拟器 UI 回归，修收藏页本地卡书名居中 |
| 2.1.19 | 删底部翻页按钮、修双页左右同页 bug |
| 2.2.0 | 九项功能：导入导出增强、搜索历史管理、预加载、关键词屏蔽、音量键翻页、返回提示、长按放大 |
| 2.2.1 | 修拷贝漫画源不可用（线路探测判据 + 图床白名单 + 节点解析） |

## 三、2.2.1 拷贝源修复要点

根因：`api.copy202602.com` 列表接口 `code=200` 但主页/详情全空，被旧判据误判为可用并锁定；图床 `sm.mangafunb.fun` 缺 Referer 返回 403；`network2` 的二维线路池解析只取每组第一个。

改动（`app/src/main/java/com/gcomic/app/data/online/CopymangaSource.kt`）：
- 线路清单以 `api.manga2026.xyz`（唯一四项全通）置首，copy/hotmangas 系列降为候补与节点来源
- 探测两段校验：列表有真实数据 → 取 `path_word` → 详情 `results.comic` 存在才判可用
- 新增判据函数：`copymangaCheckListPayload`（AVAILABLE/EMPTY_DATA/NEED_UPGRADE/BAD_CODE/MAINTENANCE/NOT_DATA）、`copymangaDetailUsable`、`copymangaLooksLikeMaintenance`
- `copymangaParseNodeDomains` 展开二维线路池并去重
- 图床白名单补 `mangafun`、`copy40xx`、`copy50xx`、`zaimanhua`
- 详情/章节/图片遇 `results:null` 自动换线并提示，不再直接报解析失败

验证：新增 `CopymangaSourceTest.kt` 13 例，全量 **123 例通过**（原 110 例）。

## 四、待办（按优先级）

1. **Fold5 真机回归 2.2.1**：长按放大（450ms / 2x）、音量键翻页、拷贝源推荐页与正文取图是否真正恢复。此前 2.2.0 从未实机回归。
2. 双页侧边按钮三处观感问题：半透明压画、位置偏低约 20dp、与底部按钮功能重复 —— 未改。
3. 腾讯动漫 / 哔哩哔哩登录 Spec 缺口，代码不可达。
4. Venera 设置页（外观/应用/数据/用户）仅按文案核对，未真机进页复核。
5. 模拟器残留可清理：`/sdcard/_tb_backup_Chapter02`、`/sdcard/_pagetest_moved`。
6. 拷贝漫画站其他线路恢复后复测（当前仅 `api.manga2026.xyz` 全通）。

## 五、对照竞品：Venera

- 包名 `com.github.wgh136.venera`，v1.6.3，Flutter，内置 33 源
- 已产出：`Venera功能清点.md`、`Venera缩放功能实测清单.md`、`Venera功能移植工时排序_长到短.txt`（42 项）、`Venera与GJcomic_应用数据导出导入差异.txt`
- 工时三档：第三档 >3 人日 8 项、第二档 16 项、第一档 14 项

## 六、已知技术现状（源码层面）

- 图源为硬编码 Kotlin 类（8 个登录源），声明式模板仅 3 个且无入口
- 无 Room / DataStore，配置走 SharedPreferences
- 网络层 OkHttp + SourceCookieJar（`Http.kt`）
- 归档仅 `java.util.zip`（zip/cbz/epub）
- 颜色有集中色板 `RdwStyle.kt`，但 46 处硬编码散落 13 个文件
- 全工程 0 处 KeyEvent（音量键翻页由 2.2.0 新增 `ReaderKeyBus.kt` 实现）
*（内容由AI生成，仅供参考）*

---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: ac3ebe67ffe8a8064708131455fb4978_142001c1e25011f189bc525400248c00
    ReservedCode1: pxKs/M7Ole7T5LZGH2Ov1152lpZeG3/TpEUmvSyKpFMa37ExM7qMiUbRG/yGAlaaGYBuXOMRqqG84FHNr8zVwNZ9kB78bhfpIVbJirg/IS3vX3RJ2dDPd8naIEPUMomG/RcTYpaFnQCXHp0F6rYMURZvwx+IjkyP0vGEFh5xSGmVNYaEs3tZkMUWVs4=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: ac3ebe67ffe8a8064708131455fb4978_142001c1e25011f189bc525400248c00
    ReservedCode2: pxKs/M7Ole7T5LZGH2Ov1152lpZeG3/TpEUmvSyKpFMa37ExM7qMiUbRG/yGAlaaGYBuXOMRqqG84FHNr8zVwNZ9kB78bhfpIVbJirg/IS3vX3RJ2dDPd8naIEPUMomG/RcTYpaFnQCXHp0F6rYMURZvwx+IjkyP0vGEFh5xSGmVNYaEs3tZkMUWVs4=
---

# GJ comic 工作交接单（截至 2026-11-17 · v2.0.11）

新对话开场直接粘这一份即可接上。

## 一、项目定位

- 工程根：`C:\GJ comic`（Kotlin + Compose，包名 `com.gcomic.app`）
- 项目性质：个人自用安卓漫画阅读器（GJ comic），由 G漫画 同源项目延伸；无账号体系，不展示网页原貌，功能必须原生壳化
- 签名：CN=Gcomic，新包可直接覆盖安装升级
- 当前日期 2026-11-17

## 二、两条不可破的 UI 红线

1. 不向用户展示网页原貌；接第三方网页必须改原生风格并带软件外壳
2. 不写解释性小字；确需解释，用圆圈感叹号 ⓘ 点击展开

## 三、设计基线

- 定稿稿：`output\ui_rdw2_shelf.png / ui_rdw2_category.png / ui_rdw2_search.png / ui_rdw2_profile.png / ui_rdw2_detail.png`（1080×2400 三倍图，1dp=2px）
- 主色唯一：清真绿 `#0E9A4C`（代码 `Rdw.Green`）；禁用 `#00C853`、高饱和橙蓝紫红、薄荷绿、渐变（封面蒙版渐变除外）
- 允许低饱和六彩仅作图标底
- 关键几何：字标 minX=59px / topY=174px 五页对齐；「新」标签 198×24px（66×8dp）直角贴封面左上；分区标题左绿竖条 6×24px（2×8dp）

## 四、当前版本状态

- 版本：`versionName 2.0.11` / `versionCode 81`
- APK：`C:\GJ comic\GJ comic_v2.0.11_release.apk`（约 12.5MB），已装模拟器
- 已验证设备：`emulator-5554`（1080×2160，坐标与 2400 高真机不同，别混用）
- 历史真机：荣耀 JDY-AN00 无线调试，配对码 542402（transport_id 会变，用 `-s emulator-5554` 最稳）

## 五、8 项整改状态（用户反馈 → 落地）

| # | 反馈项 | 状态 |
|---|---|---|
| 1 | 书名下多余绿条 | 已删，书名下无任何绿色装饰 |
| 2 | 封面渐变上应有字 | 逻辑在（观看至/更新至），**数据为空时不画字**，待用户确认是否改为恒定显示 |
| 3 | 分类筛选样式 | 已改单行横滑胶囊；本轮把选中态从绿底白字改为白底+1dp 绿描边+绿字 |
| 4 | 五页顶部 GJ COMIC 统一 | 统一走 `RdwTopBar` / `RdwBrandMark` |
| 5 | 书架内容上移 | 标签下紧接封面，统计空行已去 |
| 6 | 「新」标签样式 | 66×8dp 直角绿条，绘制在卡片裁剪外 TopStart；**仅 hasUpdate 时出现** |
| 7 | 我的页灰字版本号 | 已加，底部显示 v2.0.11 |
| 8 | 底导滚动收起 + 变窄 | 46dp，下滑收起、上滑恢复 |

本轮额外修复：书架分段标签原为「收藏 8 / 历史 0 / 最近更新 0」，改为纯文字「收藏 / 历史 / 最近更新」（稿件要求）。

## 六、源码地图

- 设计令牌与基础组件：`app\src\main\java\com\gcomic\app\ui\components\RdwStyle.kt`（`Rdw` 色板 / `RdwTopBar` / `RdwBrandMark` / `RdwChip` / `RdwUpdateTag`（66×8dp）/ `RdwSectionTitle`）
- 书架：`ui\screens\BookshelfScreen.kt`（顶部 `ShelfTabRow` 分段标签，order=listOf(1,0,2)，默认 tab=1 收藏；`HistoryCard` 与 `onlineCell` 两张封面卡片）
- 封面卡片：`ui\components\OnlineComponents.kt`（`OnlineComicCard`，含渐变蒙版 + 白字 + `shelfNewTag` 分支 / `StateHint`）
- 主壳与底导：`MainActivity.kt`（底导浮层 Box，46dp，滚动收放；返回键 2 秒内连按两次退出，`lastBackAt`）
- 分类/发现：`ui\screens\RecommendCategoryScreens.kt`（`FilterPanel` 单行横滑 + `TagChip`→`RdwChip`）
- 我的：`ui\screens\ProfileScreen.kt`（`RdwTopBar(trailing={})`，身份卡内 `RdwBrandMark` + 绿点 ⓘ，底部灰字版本号）
- 阅读设置：`ReaderSettingsScreen.kt`（原「用户信息」按钮组已删）

## 七、编译与验证命令（PowerShell）

```powershell
cd "C:\GJ comic"
# 改版本号（文件为 UTF-8，直接替换即可）
(Get-Content "app\build.gradle.kts" -Raw) -replace 'versionCode\s*=\s*81','versionCode = 82' `
  -replace 'versionName\s*=\s*"2\.0\.11"','versionName = "2.0.12"' | Set-Content "app\build.gradle.kts" -Encoding UTF8
# 编译
& "C:\Android\gradle-8.9\bin\gradle.bat" assembleRelease --console=plain 2>&1 | Out-File build.log -Encoding utf8
Select-String -Path build.log -Pattern "^e: file|BUILD SUCCESSFUL|BUILD FAILED"
# 装包与截图
$adb="C:\Android\Sdk\platform-tools\adb.exe"; $s="emulator-5554"
& $adb -s $s install -r "app\build\outputs\apk\release\app-release.apk"
& $adb -s $s shell screencap -p /sdcard/x.png; & $adb -s $s pull /sdcard/x.png "C:\GJ comic\x.png"
# 取控件真实坐标（换分辨率/换设备必做）
& $adb -s $s shell uiautomator dump /sdcard/u.xml; & $adb -s $s pull /sdcard/u.xml "C:\GJ comic\u.xml"
```

模拟器 1080×2160 底导中心坐标：推荐 152、分类 346、搜索 540、书架 734、我的 928，y=2047。**换设备必须重新 dump，写死坐标会点进详情页。**

## 八、经验教训（照做能省返工）

1. 用户说「某页某处不对」，先裁剪稿件对应区域放大 + dump 真机坐标比对，禁止凭记忆改
2. 每轮改完必须真机截图核验，不能只看代码
3. 同名文件会被前端缓存，交付截图一律带版本后缀（`v211_xxx.png`）
4. adb 多设备/重连后 transport_id 会变，统一用 `-s emulator-5554`
5. PowerShell 链式命令里 `pull` 输出会中断后续语句，关键步骤拆开执行
6. 交付前把产物拷到会话 `output\` 并登记，正文给 yyb-product 卡片

## 九、待用户决策 / 未完成

1. **封面渐变白字与「新」绿条**：是否要「无论有无数据，封面底部恒定显示书名/话数、封面左上恒定显示新标签」？当前是有数据才显示
2. 是否推真机（荣耀 JDY-AN00）做最终验收
3. 工程未执行 `git init`，目前靠 APK 命名追溯版本
4. `README` 落后于现状，未更新
5. ~~`C:\GJ comic` 根目录残留大量中间文件与旧截图，未清理~~ —— **已完成（2026-11-17）**：根目录、`history\` 根层及历史会话产物共归档 400+ 文件，目录结构见 `docs\项目目录结构说明.md`
6. P3 极简版是否加导出/导入，尚未决定

## 十、本轮产物

- `output\GJ comic_v2.0.11_release.apk`
- `output\GJ comic_8项整改核验表_v2.0.11.md`
- `output\01_我的页_v2.0.11.png`
- `output\02_书架页_标签纯文字.png`
- `output\03_书架页_内容上移.png`
- `output\04_分类页_胶囊筛选.png`
- `output\05_阅读设置_无用户信息按钮.png`
*（内容由AI生成，仅供参考）*

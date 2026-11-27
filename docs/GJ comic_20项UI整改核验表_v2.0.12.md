---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: ac3ebe67ffe8a8064708131455fb4978_b894a040e27311f189bc525400248c00
    ReservedCode1: 10WgOnPAZdk2tx5aZDvZ76/OXC20vFvEHBoZsS91+eYiF0Lcl7Tw6k1Si3zu3n4hKboDKlkpO3Vt8RpxdbU2kAmnXRs9M/jm8ENKxZuM24MF+V5WcxX3BLMVkr0AV48ZSsuMBSn8jS31W2JCS9XsWRtPF1Tfdz/Zm1s1MV+ktNNalXelMe88DDWSTfA=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: ac3ebe67ffe8a8064708131455fb4978_b894a040e27311f189bc525400248c00
    ReservedCode2: 10WgOnPAZdk2tx5aZDvZ76/OXC20vFvEHBoZsS91+eYiF0Lcl7Tw6k1Si3zu3n4hKboDKlkpO3Vt8RpxdbU2kAmnXRs9M/jm8ENKxZuM24MF+V5WcxX3BLMVkr0AV48ZSsuMBSn8jS31W2JCS9XsWRtPF1Tfdz/Zm1s1MV+ktNNalXelMe88DDWSTfA=
---

# GJ comic 20 项 UI 整改核验表（v2.0.12）

> 版本：**v2.0.12**（versionCode 82）
> 交付包：`release\GJ comic_v2.0.12_release.apk`（12,525,911 字节，2026-11-17 17:46:44，SHA256 `975110082ADF272C7D174279D811EC745313D85775E23BEB7893297E4EDB2E27`）
> 验收设备：emulator-5554（1080×2340，密度 440dpi，1dp = 2.75px）
> 验收截图：`screenshots\v2.0.12\`（26 张，`v212_` 首轮 / `v212b_` 复验 / `v212c_` 缺陷修复后定点核验）

---

## 一、A 组：第一批 13 项

| # | 需求原文 | 实现位置 | 核验结论 | 证据 |
|---|---|---|---|---|
| 1 | 底部导航栏上下宽度窄一些，绿点放在文字上方 | `MainActivity.kt` 底导 | 已实现。高度 46dp→40dp；导航项只有文字，选中项绿字加粗，绿点在文字正上方 | `v212_13_profile_swipe.png` |
| 2 | 缩到屏幕底部时不要完全消失，留小白条露出绿点 | `MainActivity.kt`（`NAV_BAR_COLLAPSE_SHIFT = 26.dp`） | 已实现。收起时整体仅下沉 26dp，不淡出，底端保留白条并露出绿点 | `v212_10_nav_collapsed.png` |
| 3 | 我的页两处 GJ COMIC 样式重复，另构思一种样式 | `ProfileScreen.kt`（身份卡字标） | 已实现。顶栏用 `RdwBrandMark`；身份卡改为小号分段式「绿 GJ · 灰点 · 字距拉开的 COMIC」，两处样式不再相同 | `v212_07_profile.png` |
| 4 | GJ COMIC 后图标为绿色圆角方形+白色 `>`，尺寸与下方四图标相同 | `ProfileScreen.kt`（31dp 方块 + 18dp `ChevronRight`，色 `Rdw.Green`） | 已实现。图标为 #0E9A4C 圆角方块内白色右箭头 | `v212c_06_profile.png` |
| 5 | 不能上下划动的页面（我的页、书籍不足的其他页）滑动时不隐藏导航栏 | 本轮修复：新增 `ui\NavBarState.kt` 展开请求总线 + `MainActivity` 路由级重置 + `BookshelfScreen` 以 `canScrollForward/canScrollBackward` 判定不可滚动即请求展开 | **本轮修掉的缺陷**。修复前书架收起后切到「最近更新」空页/我的页，底导仍隐藏且坐标退化 0,0；修复后切分页、切我的页、回书架均立即展开（[115,2044]–[891,2072]） | `v212c_04`～`v212c_07` |
| 6 | 滑动到底部后继续划动，隐藏的导航栏再出现 | 同上（滚到底不可再前滚即触发展开） | 已实现 | `v212_11_nav_restored.png` |
| 7 | 「回到最上」按钮上移，不被导航栏挡住 | `BookshelfScreen.kt` 等 5 处 `BackToTopButton`，`bottom = 84.dp` | 已实现。按钮 y1885–1951，底导 y2044 起，无重叠 | `v212_12_back_to_top.png` |
| 8 | 有更新提示从封面最上方绿条改为：下移、右侧内缩、上下加宽、加黑色阴影、写白色「新」字 | `OnlineComponents.kt`（`shelfNewTag` 分支） | **本轮补验**。实测：底色 #0E9A4C、距封面顶 9.1dp、距右边缘内缩 8.4dp、标签高 22.2dp / 宽 29.1dp、下缘 14px 柔和黑阴影过渡、字为纯白「新」（243 个 ≥240 纯白像素） | `v212c_02_new_tag_zoom.png` |
| 9 | 封面下半黑色蒙版：第一行阅读记录章节、第二行最近更新章节；未读不显示第一行 | `OnlineComponents.kt`（`readCaption` / `updateCaption`） | **本轮修掉的缺陷**。修复前读最新话后出现两行完全相同文字；现两行文本相同时只渲染一行（保留阅读记录白色 SemiBold），未读仍只显示最近更新一行 | `v212c_03_caption_zoom.png` |
| 10 | 书名与作者名之间加横向绿色装饰条，分组名称前的绿条同款替换 | `RdwStyle.kt::RdwDecorBar`（16×2dp 圆角），用于 `OnlineComponents.kt`、`BookshelfScreen.kt`、`RecommendCategoryScreens.kt` | 已实现，四处统一同款 | `v212_01_shelf.png` |
| 11 | 详情页章节列表改为每行 4 话 | `ChapterButtonGrid` | 已实现。实测 01–04、05/06/7.1/7.2 均为 4 列 | `v212_06_detail.png` |
| 12 | 「上次读到」文字移到封面右侧、最近更新时间下方 | `OnlineDetailScreen.kt` | 已实现。右侧字段顺序：作者 → 来源 → 连载状态 → 主题标签 → 更新至 → 上次读到；封面下方已无居中「上次读到」 | `v212_06_detail.png` |
| 13 | 开始阅读 / 已收藏 / 评论三按钮圆角背景上下变窄 | `OnlineDetailScreen.kt::DetailActionButton`（`padding(vertical = 6.dp)`，三按钮共用保证等高） | 已实现 | `v212_06_detail.png` |

---

## 二、B 组：新增 7 项

| # | 需求原文 | 实现位置 | 核验结论 | 证据 |
|---|---|---|---|---|
| 1 | 我的页四个设置入口仍是旧样式，按新版 UI 另作样式 | `ProfileScreen.kt` | 已实现，改为卡片式入口（阅读设置 / 下载管理 / 图源 / 缓存管理） | `v212_07_profile.png` |
| 2 | 阅读辅助中新增时间、电量、标题等展示元素开关 | `ReaderSettings.kt` / `ReaderSettingsScreen.kt` / `ReaderStage.kt` | 已实现，阅读辅助现为 5 项：屏幕常亮、显示页码、显示时间、显示电量、显示章节标题；阅读器内实测顶部显示 08:17、100%、第01话 | `v212_08_reader_settings.png`、`v212_08b_reader_hud.png` |
| 3 | 屏幕最上方 GJ COMIC 横条加淡灰色背景 | `RdwStyle.kt`（顶栏淡灰底色） | 已实现，实测背景像素 **#F2F4F3**，与页面白底可区分 | `v212_09_topbar.png` |
| 4 | 搜索页两个放大镜冲突，删掉靠上的 | `DiscoverScreen.kt` 顶栏（已移除顶栏图标） | 已实现，仅搜索框内 1 个放大镜 | `v212_04_search.png` |
| 5 | 搜索结果返回时先回空白搜索页，再返回设定的启动页 | `DiscoverScreen.kt` 返回链路 | 已实现：有结果时返回键先清空回空白搜索页（保留历史搜索与图源），已清空时再返回启动页 | `v212_05_search_empty.png` |
| 6 | 推荐与分类页「推荐」「分类」文字与下方内容左对齐 | `RecommendCategoryScreens.kt` | 已实现 | `v212_02_recommend.png`、`v212_03_category.png` |
| 7 | 推荐页书名与作者名（或最新章节）两行间隔过宽 | `OnlineComponents.kt` 封面卡文本行距 | 已实现，行距已与书架等其他页面统一 | `v212_02_recommend.png` |

---

## 三、本轮实际修复的 3 个缺陷

| 缺陷 | 文件 | 修复内容 |
|---|---|---|
| 底导收起状态跨页面残留 | 新增 `ui\NavBarState.kt`；`MainActivity.kt`；`BookshelfScreen.kt` | `LaunchedEffect(currentRoute)` 进入主页面强制展开；订阅 `NavBarState.expandRequest`；书架以 `canScrollForward/canScrollBackward` 判定不可滚动即请求展开（覆盖空态与条目不足一屏） |
| 封面蒙版两行文字重复 | `OnlineComponents.kt` | 第二行渲染条件改为 `updateCaption != null && updateCaption != readCaption` |
| 「有更新」链路无真实数据 | `UpdateChecker.kt`（只读核实，未改代码） | 链路正常：`probe()` 取详情 `updated` 为 marker → 比对 `snapshot[key]` → `updatedKeys` 合并 → 书架 `hasUpdate` / `recentUpdated`。用回退快照构造真实数据后触发，标签与最近更新分页均正常 |

---

## 四、遗留待定

1. 四个设置入口的图标底色为浅薄荷绿，与「主色唯一 #0E9A4C」规范冲突，是否统一改为主色 —— 待定。
2. 我的页右侧箭头图标 31dp 与下方四个入口图标未做逐像素尺寸比对 —— 待定。

---

## 五、数据与状态变更说明

- 验收期间为构造测试数据，书架新增收藏：《咱们非要把漫画书店干黄吗？！》《旁观者的恋爱》《我喜欢的人所喜欢的人》《和另有隐情的伯爵大人……》；如需还原可在书架内取消收藏。
- 模拟器更新检查快照文件曾回退（备份：`/data/local/tmp/gcomic_update_check.bak.xml`），阅读最新话后 `hasUpdate` 已按预期自动清除。
- 未更新工作交接单（按用户要求，交接单不随每次版本同步）。
*（内容由AI生成，仅供参考）*

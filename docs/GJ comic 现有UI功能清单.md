---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: ac3ebe67ffe8a8064708131455fb4978_0ef4d5e7e7ba11f1961f525400f8a581
    ReservedCode1: S0BqChrlEYMWdz1CxMxxmp9Fqi9hQvL7tP+qgzsfwP7SH4FU3Hk2OudrMQawgXp1J+iTcamkw5LAid7yhO2VAUoZ1WsIWXDJkoKyEEpLFbofXsAO9Q5yekhv7bn/S2YLs+gjDYhb8lVFJxiuhPIZWUwLgNmjrwsMIRFk7rv76d3LjIuEBKLED5Fo8fY=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: ac3ebe67ffe8a8064708131455fb4978_0ef4d5e7e7ba11f1961f525400f8a581
    ReservedCode2: S0BqChrlEYMWdz1CxMxxmp9Fqi9hQvL7tP+qgzsfwP7SH4FU3Hk2OudrMQawgXp1J+iTcamkw5LAid7yhO2VAUoZ1WsIWXDJkoKyEEpLFbofXsAO9Q5yekhv7bn/S2YLs+gjDYhb8lVFJxiuhPIZWUwLgNmjrwsMIRFk7rv76d3LjIuEBKLED5Fo8fY=
---









# GJ comic 现有 UI 功能清单（源码实测）

工程根目录：`C:\GJ comic`
源码目录：`C:\GJ comic\app\src\main\java\com\gcomic\app`

本清单只记录代码中真实存在的元素，不包含任何推测。所有条目附 `文件:行号` 证据。

> 封面网格列数口径（v2.1.3 起沿用，已发版 vc103）：推荐 / 分类 / 搜索 / 书架四个列表页统一由 `ui\components\FoldableCoverGrid.kt` 的 `rememberCoverGridColumns()` 取列数，内部调用 `FoldableLayout.gridColumnsFor(widthDp, heightDp)`（`data\FoldableLayout.kt:140`）复用 `isExpandedLike` 折叠屏展开判定：**展开 4 列（同屏 4 本）、非展开 3 列**；上表各页「主体形态 / 卡片排布」行已按此口径记录。
>
> 分栏口径（v2.1.3 起沿用，已发版 vc103）：`FoldableLayout.gridColumnsFor` 增加 `splitPane` 参数，为 `true` 时固定返回 `SPLIT_PANE_COLUMNS = 2`（与窗口尺寸无关）；`rememberCoverGridColumns()` 优先读取 `LocalCoverGridColumns` 覆盖值，`ui\screens\SplitDetail.kt` 的 `SplitDetailScaffold` 在分栏时注入 2。因此**同一列表页在整屏时为 4 / 3 列，处于详情分栏左栏时固定 2 列**，页面自身不感知分栏状态。
>
> 阅读器顶栏与侧边翻页口径（v2.1.15，已发版 vc115，**撤销 v2.1.14 的全局单页步进**）：阅读界面点屏幕中间弹出控制栏后，屏幕**左右两侧各出现一个常驻翻页按钮**（左「上一页」/ 右「下一页」，见第 10 节），**只有这两个按钮点击一次移动 1 页**（双页排版为 2-3 → 3-4 的单页推进或同屏内偏移）；屏幕左右 1/3 点击、左右滑动仍为**一次翻两页**（**底栏「上一页 / 下一页」按钮已在 v2.1.19 整块删除**，见第 10 节）（双页排版按屏前进，1-2 → 3-4）；顶栏**只保留返回与设置两个图标**，原位于设置按钮左侧的「双页设置」下拉已在 v2.1.13 删除。
>
> 阅读器横向页识别与排屏口径（v2.1.17，已发版 vc117，**重做 `data\PageSpread.kt` 排屏规划**）：页图解码后按宽高比判定——**宽 > 高即横图**（`isLandscape(width, height)` 要求宽、高均 > 0 且宽严格大于高，任一为 0 / 负值按纵向处理）。**v2.1.19 起横图恒独占一屏，且不再在相邻屏重复出现**（v2.1.17「纵页 + 横图并排、下一屏再独占重复一次」的做法已废弃，该做法正是双页模式左右两栏偶发同页的根因之一）：并排规则简化为——起页为横图 → 该屏 1 页（独占）；起页为纵向图但其下一页是横图 → 该屏 1 页（只放这张纵页，横图留给下一屏独占，**绝不为横图让路把竖图与横图硬并排后又重复**）；其余 → 2 页。整章槽位（每屏起页 / 页数 / 每页横图标记）由 `PageSpread.plan(pageCount, columns, stepPages, isLandscape)` 一次性规划，`goToPage` / 切章 / 切单双页按 `PageSpread.screenOf(page)` 对齐并清零 `spreadOffset`，页码「起-止 / 总数」按该屏实际页数显示。**硬约束：绝不为横图让路把竖图退化成单屏**。详见第 10 节。
>
> 对应版本产物（2026-11-24，v2.2.0）：`versionCode 120` / `versionName 2.2.0`，`C:\GJ comic\release\GJ comic_v2.2.0_release.apk`（12,575,059 字节 / 约 11.99 MB）；SHA256 `603D643BE991818DBE9C7FE2EB43ECEF1B5FEF0D0A26DA191CB8CCB7BFFCF7A4`，MD5 `E625DB85C10A57733C31EDB3271EDD6E`。上一版（2026-11-24，v2.1.19）：`versionCode 119` / `versionName 2.1.19`，`C:\GJ comic\release\GJ comic_v2.1.19_release.apk`（12,575,063 字节 / 约 11.99 MB）；SHA256 `CB3289905E937FF938199A0CFE029A08657CD8941F2A1615458A5DA4BCBA679B`，MD5 `F0BC5645F9D60EF098E852FFBE6770CB`。上一版（2026-11-24）：`versionCode 118` / `versionName 2.1.18`，`C:\GJ comic\release\GJ comic_v2.1.18_release.apk`（12,575,063 字节 / 约 11.99 MB），SHA256 `86E929EC1B8469FB45330C655E73971E8F5FBF71B1959F05828FB6D51F4582A2`，MD5 `C992ACE7A2BA6C789594BACD00FE64DF`；再上一版（2026-11-24）：`versionCode 117` / `versionName 2.1.17`，`C:\GJ comic\release\GJ comic_v2.1.17_release.apk`（12,575,063 字节 / 约 11.99 MB），SHA256 `19E4ACB489C21F41B3022C4CE78D6CFE9BB2B7666D50E1E58246E05DF7722904`，MD5 `A512816D20E8A6B0A30CFA82829490E8`。
> 2.2.x 功能口径（2026-11-24，v2.2.0 / vc120，七项一次落地）：**① 搜索历史**：历史区标题行「搜索历史」右侧有「清空」按钮（`persistHistory(emptyList())`，把 `gj_search_history` 的 `kw` 写空），每个历史词右侧有删除图标（`contentDescription="删除该条"`，`persistHistory(history - kw)` 只删该条），上限 10 条、最新在前，为空时整块隐藏。**② 音量键翻页**：`MainActivity.onKeyDown` 拦截 `KEYCODE_VOLUME_UP`（下一页）/ `KEYCODE_VOLUME_DOWN`（上一页），仅 `repeatCount == 0` 触发，经 `data/ReaderKeyBus.kt` 的 `requestTurn(forward)` 转给阅读页登记的 `stepSinglePage` 并 `return true` 吞掉事件——**不改变系统音量**；开关在「我的 → 阅读设置 → 在线阅读 → 音量键翻页」（默认关闭），关闭或不在阅读页时不拦截。**③ 未收藏返回提示**：在线阅读页返回时 `FavoritePrompt.mark(comic.key)`，在线详情页挂 `LifecycleEventObserver`，`ON_RESUME` 时 `consume(key)` 命中且未收藏则弹「《书名》还没有加入书架，是否收藏？」；已收藏不弹，同一本书只提示一次。**④ 长按放大 + 放大态平移**：`ui/components/ZoomablePage.kt` 新增 `LONG_PRESS_MS = 450` / `LONG_PRESS_SCALE = 2f`——未放大态按住 450ms 以按下点为锚点放大 2x；期间抬手（点击翻页）、位移（翻页 / 滚动）、落下第二指均判定非长按并交还原手势；放大态单指拖动被消费为平移，父级翻页与滚动不响应，缩回 1.0x 位移归零；双指捏合 1x–4x 不变。**⑤ 预加载数量可调**：「阅读设置 → 在线阅读 → 预加载数量」0–5 章（默认 2）。**⑥ 关键词屏蔽**：「阅读设置 → 关键词屏蔽 → 屏蔽词管理」可查看列表、新增 / 删除、全选与多选删除；命中词（书名 / 作者 / 题材，忽略大小写）的在线漫画在搜索 / 推荐 / 分类 / 书架隐藏。**⑦ 导入导出用户设置**：入口位置不变（「我的」身份卡下方两个圆形动作块）；导出时静默把用户设置写入备份 JSON（无额外提示选项），导入确认弹窗新增「同时导入用户设置」可勾选项（**默认不勾选**）。
>
> 书架卡片书名对齐口径（v2.1.18，已发版 vc118）：**本地漫画卡（`ComicCard`）与在线卡（`OnlineComicCard`）、历史页卡片书名统一左对齐**。`ui\components\ComicCard.kt` 的书名 `Text` 与「N 话」行 `textAlign` 均为 `TextAlign.Start`，书名区 padding 为 `top = 6.dp` / `start = 2.dp` / `end = 2.dp`（在线卡为 `top = 0.dp` / `start = 2.dp` / `end = 2.dp`，横向口径一致）；卡片外层 `Column` 的 `horizontalAlignment = Alignment.CenterHorizontally` 保留，仅文字行内对齐改左起，封面尺寸 / 网格列数 / `maxLines = 1` + 省略号 / 行高字号均不变。改前收藏页本地卡书名居中（实测左留白 79px），在线卡与历史页左留白 6px。


## 0. 页面与真实文件映射

| 页面 | 真实文件 | Composable 起始行 |
|---|---|---|
| 推荐 | `ui/screens/RecommendCategoryScreens.kt` | `fun RecommendScreen` L130 |
| 分类 | `ui/screens/RecommendCategoryScreens.kt` | `fun CategoryScreen` L701 |
| 搜索 | `ui/screens/DiscoverScreen.kt` | `fun DiscoverScreen` L68 |
| 我的 | `ui/screens/ProfileScreen.kt` | `fun ProfileScreen` L48 |
| 书架 | `ui/screens/BookshelfScreen.kt` | `fun BookshelfScreen` L285 |
| 详情（本地） | `ui/screens/DetailScreen.kt` | `fun DetailScreen` L60 |
| 详情（在线） | `ui/screens/OnlineDetailScreen.kt` | `fun OnlineDetailScreen` L80 |

注：不存在独立的 `SearchScreen.kt`，搜索页即 `DiscoverScreen.kt`；详情页为本地 / 在线双份实现。

底部导航 5 项（`MainActivity.kt`）：

| 序号 | route | 显示文字 | 图标 | 证据 |
|---|---|---|---|---|
| 1 | recommend | 推荐 | Icons.Filled.Recommend | MainActivity.kt:112 |
| 2 | category | 分类 | Icons.Filled.Category | MainActivity.kt:113 |
| 3 | search | 搜索 | Icons.Filled.Search | MainActivity.kt:114 |
| 4 | bookshelf | 书架 | Icons.Filled.ImportContacts | MainActivity.kt:115 |
| 5 | profile | 我的 | Icons.Filled.Person | MainActivity.kt:116 |

导航栏渲染：`MainActivity.kt:183`（NavigationBarItem）。

---

## 1. 推荐页 RecommendScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部标题 | 文字「推荐」，20sp、Bold、主色 | RecommendCategoryScreens.kt:274-275、1310-1314 |
| 顶部图源切换 | 标题右侧「图源名 + 下箭头」下拉（SourceSwitcher），contentDescription=「切换图源」；仅在可用图源 >1 时显示 | 1317-1319、1350-1358 |
| 顶部刷新 | 右上角 IconButton，contentDescription=「刷新」 | 1324-1326 |
| 加载指示 | 有内容时用顶部下拉刷新指示器；无内容用中央 LoadingBox；页头不显示转圈 | 142、187、1322-1323 |
| 主体形态 | 竖向 LazyColumn，按「分区」纵向排列；分区标题行 + 内容行 | 301 |
| 分区标题 | 分区名（16sp SemiBold）+ 条目数（「N 部」，STRIP 风格为「N 个」）+ 「换一批」（仅 swappable 分区）+ 「收起/展开」 | 450-472、460-465、488-492 |
| 卡片排布 | VERTICAL 风格：非展开每排 3 个、折叠屏展开每排 4 个（列数由 `rememberCoverGridColumns()` 取 `FoldableLayout` 判定），逐行向下（非横滑）；BANNER / STRIP / wide 分区保持单行横滑；末行不足补占位 | 145、343、358、415-418 |
| 列表项字段 | `item.title` + `item.subtitle`（封面图上叠字），无作者 / 进度 / 更新时间 | 324-363 区间卡片渲染 |
| 点击跳转 | `onOpenComic(src, pathWord)` → 路由 `online_detail/{sourceId}/{pathWord}` | 251-253；MainActivity.kt:315-322 |
| 异常态 | 「没有可用的图源」/「加载失败」StateHint；分区刷新失败行内提示「刷新失败：…」 | 283-294、381-384 |
| 其他交互 | 右下角「回到顶部」按钮（滑动一段后出现）；分区「换一批」无更多时 Toast「「分区名」暂无更多内容」 | 259、395、231 |
| 图源切换入口 | 有，顶部标题右侧下拉 | 1317-1319 |

---

## 2. 分类页 CategoryScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部标题 | 文字「分类」 | RecommendCategoryScreens.kt:900-901 |
| 顶部图源切换 | 同一 PageHeader 组件，标题右侧 SourceSwitcher 下拉 | 900（调用 PageHeader）、1317-1319 |
| 顶部刷新 | 右上角刷新 IconButton | 1324-1326 |
| 主体形态 | LazyVerticalGrid：非展开 **3 列**、折叠屏展开 **4 列**（`GridCells.Fixed(columnsPerRow)`，列数由 `rememberCoverGridColumns()` 取 `FoldableLayout` 判定） | 728、969 |
| 筛选区（整行 span） | 多维筛选：`CategorySortBar`（BlockTitle「排序」+ TagChip 单选）+ 站点公告小字（11sp）+ `FilterPanel`（每维一个 BlockTitle，选项含「全部」） | 951-974、1134-1150、1158-1177 |
| 图块版式（哔咔类站点） | 分类入口宫格：封面 + 底部标题，选中主色描边；BlockTitle「分类」 | 1036-1049、1071-1121 |
| 结果区标题 | 「作品列表」（15sp SemiBold）+ 右侧「共 N 部」 | 976-981、1204-1209 |
| 列表项字段 | `OnlineComicCard`：封面（3:4）+ 书名（1 行，居中）+ 作者（1 行，居中）；无进度 / 更新时间 | 981-982；OnlineComponents.kt:141-251 |
| 点击跳转 | `onOpenComic(src, comic.pathWord)` → `online_detail/...` | 884-885 |
| 分页 | 行内提示「加载中…」/「已全部加载」/ 带 total 的提示 | 1004-1017 |
| 空态 | InlineHint「该分类下暂时没有作品」「换个分类图块试试」/ InlineHint「没有符合条件的作品」「换个分类或筛选条件试试」 | 996-1000 |
| 异常态 | 「没有可用的图源」/「加载失败」/「分类加载失败」 | 912-934 |
| 图源切换入口 | 有，顶部标题右侧下拉（换源即丢弃旧源筛选维度、结果与分页进度） | 1317-1319、832-844 |

---

## 3. 搜索页 DiscoverScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部标题 | 文字「搜索」，26sp | DiscoverScreen.kt:194-200 |
| 搜索框 | OutlinedTextField，placeholder=「搜索漫画，如：爆漫王」，右侧搜索图标（contentDescription=「搜索」），键盘回车即搜 | 202-213 |
| 图源过滤 / 切换 | 横向滚动 Row，标签「图源」+ 每个启用图源一个 Surface 胶囊（选中=primaryContainer）；点其它图源会清空结果并在有关键词时自动重搜 | 225-258 |
| 搜索历史（v2.2.0 补齐管理） | 有：本机 `SharedPreferences("gj_search_history")` 的 `kw`（换行分隔、上限 10 条、最新在前），仅在未发起搜索时展示，胶囊横向换行排列，点词回填并搜索。**管理**：标题行「搜索历史」右侧「清空」按钮一键清空；每个词右侧删除图标（`contentDescription="删除该条"`）只删该条；为空时整块隐藏 | DiscoverScreen.kt:177-195（读写）、331-334（注释口径）、369-381（清空按钮）、391-414（胶囊与单条删除） |
| 热门 / 推荐词 | **无** | 同上 |
| 多源聚合 | **无**，单图源检索；仅在无命中 / 被风控时提供「在其它图源找同名作品」三级文字按钮（CrossSourceSearchDialog） | 290-292、316-318、374-384 |
| 结果分组 | 不分组，单网格平铺 | 324-363 |
| 结果形态 | LazyVerticalGrid：非展开 **3 列**、折叠屏展开 **4 列**（`GridCells.Fixed(columnsPerRow)`，列数由 `rememberCoverGridColumns()` 取 `FoldableLayout` 判定），卡片 `OnlineComicCard`（封面 + 书名 + 作者） | 108、481；卡片 324-333 |
| 分页 | 单行 span 项：「加载更多」按钮 / 转圈 / 「没有更多了」 | 335-359、341-357 |
| 空态 | StateHint「没有找到相关漫画」+ detail「换个关键词再试试，或切换其他图源」，可「网页搜索」/「在其它图源找同名作品」 | 309-318 |
| 未搜索态 | StateHint「搜索在线漫画」（webOnly 图源为「网页检索」）+ detail「当前图源：X」+ info 说明 | 298-306 |
| 加载态 | searching 时内容区加载；分页 loadingMore 为 24dp 转圈 | 341 |
| 失败态 | StateHint「加载失败」（error）+ 可选「网页搜索」+「在其它图源找同名作品」 | 280-292 |
| 无可用图源态 | StateHint「没有可用图源」+ info「请到「设置 → 图源管理」添加仓库，或恢复已移除的内置图源」 | 90-94 |
| 点击结果 | `onOpenComic(comic)` → `online_detail/...` | 332-333 |
| 搜索范围 | 仅「图源」维度单选，无其它范围（如作者 / 完结状态）过滤 | 225-258 |

---

## 4. 我的页 ProfileScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部标题 | 文字「我的」，24sp Bold 主色 | ProfileScreen.kt:80-85 |
| 头部卡片 | 一张 Surface：52dp 圆形渐变头像位（色 0xFF0E9A4C→0xFF0A7A3C，内含白字「G」）+ `AppInfo.NAME` + 「v{版本}」 | 88-118（L106 为「G」，L110 为应用名，L113 为版本） |
| 账户相关内容 | **无任何登录 / 账号 / 头像上传 / 昵称 / ID / 退出登录**；头像位是纯装饰的字母 G 圆形 | 88-118 |
| 菜单条目（5 条，逐条） | 阅读设置 → `reader_settings`；下载管理（描述「已下载 N 话」，无下载时描述为空）→ `downloads`；图源 → `sources`；缓存管理 → `cache`；关于 → `about` | 65-71（条目定义）、133-139（点击路由）、MainActivity.kt:266、292、295、299、302 |
| 条目样式 | 左图标（主色 20dp）+ 主标题 15sp + 可选描述 12sp + 右箭头；条目间 HorizontalDivider（左侧缩进 50dp） | 144-174 |
| 导入 / 导出阅读记录（v2.2.0 增设置项） | 身份卡下方两个圆形动作块：「导出阅读记录」（写备份 JSON，成功 toast 含「用户设置已一并写入」，导出时无额外勾选 / 提示）、「导入阅读记录」（选文件 → 二次确认弹窗）；弹窗含「覆盖 / 合并」二选一 + 三个可勾选项「导入收藏记录（含分组）」「导入阅读进度」「**同时导入用户设置**」（默认不勾选），三项全不选时确认按钮不可用 | ProfileScreen.kt:245-260（动作块）、138-149（导出与 toast）、423-513（确认弹窗与 `importSettings`）、504-508（`UserBackup.Options(settings = importSettings)`） |
| 图源切换入口 | **无**（仅「图源」菜单进入图源管理页） | 65-71 |

---

## 5. 书架页 BookshelfScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部标题 | 固定文字「书架」，24sp Bold 主色（切 Tab 不变） | BookshelfScreen.kt:789-796 |
| 标题右侧统计 | 两行 11sp：「本地 N 本」（扫描中显示「正在扫描本地漫画…」）/「收藏 N 项 · M 本有更新」 | 799-810 |
| 顶部图标按钮 | 「清空历史」（仅历史 Tab 且历史非空）；「更多」（DropdownMenu）；「检查所有书籍更新」刷新按钮（检查中显示转圈） | 818-820、827-828、911-918 |
| 更多菜单项 | 多选 / 分组管理 / 导入本地漫画 / 清除更新状态 / 搜索（切为「关闭搜索」） | 834-901 |
| 搜索 | 工具栏内嵌搜索框，placeholder：「搜索书名 / 作者」（书架、最近更新）或「搜索书名 / 章节名」（历史），带清空按钮 | 924-936 |
| Tab | TabRow 3 项：「书架」「历史」「最近更新」 | 946-965 |
| 主体形态 | LazyVerticalGrid：非展开 **3 列**、折叠屏展开 **4 列**（`GridCells.Fixed(columnsPerRow)`，列数统一由 `rememberCoverGridColumns()` 取 `FoldableLayout` 判定）；本地漫画与在线收藏**不分区的混合网格**（在线收藏在分组数 ≥2 时按分组显示，可折叠；分组标题行整行 span，组内网格与平铺网格列数一致） | 419、1091；分组 967-986、1003-1023 |
| 本地卡片字段 | `ComicCard`：封面（3:4）+ 书名（1 行）+ 「N 话」；**v2.1.18 起书名与「N 话」行 `textAlign = TextAlign.Start`（改为左对齐，padding `top = 6.dp` / `start = 2.dp` / `end = 2.dp` 与 `OnlineComicCard` 同口径），与在线卡、历史页统一** | 987-999；ComicCard.kt:102、128-140（书名 Text 约 L135、话数行约 L147） |
| 在线卡片字段 | `OnlineComicCard` 书架样式：封面 + 书名 + 「观看至：X（未阅读）」+「更新至：Y（未知）」两行 9sp 小字；有更新时封面红色描边 + 右上角「更新」角标 | 663-684；OnlineComponents.kt:211-238、168-192 |
| 历史卡片字段 | `HistoryCard`：书名（空则「未知漫画」）+ 章节名（空则「已阅读」）+ 阅读时间 | 231-283（L256-273） |
| 点击跳转 | 本地漫画 `onComicClick(comic)` → `detail/{comicId}`；在线收藏/更新 `onOnlineComicClick(comic)` → `online_detail/{sourceId}/{pathWord}`；历史项同样按历史类型跳转 | 986-999、663-671；MainActivity.kt:409-414、315-322 |
| 多选态 | 顶部变「退出多选」X + 「已选 N」+「全选」+「分组」+「排序」+ 删除（红）+ 更多菜单（清空阅读记录 / 移动到分组 / 书架排序） | 700-781 |
| 长按 | 在线卡片长按进入多选；本地卡片长按 Toast「本地漫画文件请在文件管理中删除」；「最近更新」不进入多选 | 673-676、996-998 |
| 拖拽排序 | 多选态下长按拖动，落位保存并 Toast「书架顺序已保存」 | 597-660 |
| 空态 | 「书架还是空的，去「搜索」页搜索并收藏漫画吧」/「没有找到与「X」匹配的本地漫画或收藏」/「还没有阅读记录，读过的漫画会显示在这里」/「暂无更新记录，检查到收藏有新章节后会显示在这里」 | 1030-1064 |
| 权限态 | PermissionHint「需要「图片和视频」读取权限」 | 204-221、978-981 |
| 其他 | 回到顶部按钮；分组管理弹窗（新建/重命名/上移/下移/改名/删除/完成）；移动到分组弹窗；删除所选弹窗（「将从书架移除所选 N 项…不会删除本地漫画文件」）；导入本地漫画弹窗（zip / cbz / epub） | 1076、1083-1196、1202-1227、1232-1248、466-521 |
| 图源切换入口 | **无**（书架页无任何图源选择 / 换源控件） | 全文无 SourceSwitcher / SourcePickerDialog |

---

## 6. 本地详情页 DetailScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部栏 | TopAppBar：标题为空（`title = {}`），仅左侧返回箭头（contentDescription=「返回」） | DetailScreen.kt:109-119（L111 空标题，L115 返回） |
| 封面 | `ComicCover` 宽 **110.dp**，内部宽高比 **3:4** | DetailScreen.kt:129-132；ComicCard.kt:73 |
| 头部字段（自上而下） | 书名（19sp Bold，可点→选源搜同名）→ 作者（13sp，空则「未知作者」，可点→选源搜）→「来源：本地漫画」（12sp 主色，可点→选源）→「连载状态：已完结」（硬编码 12sp）→ 胶囊「共 N 话」 | DetailScreen.kt:138-183 |
| 操作按钮 | 只有 1 个：「开始阅读」/「继续阅读」（PlayArrow 图标，主色胶囊，位于封面信息区下方一整行）；有进度时右侧跟「上次读到：章节名 第 N 页」 | DetailScreen.kt:188-230（L213 文案） |
| 无的按钮 | 无收藏、无下载、无评论按钮、无换源按钮 | DetailScreen.kt:188-230 |
| Tab | TabRow 3 项：「简介」「章节」「评论」 | DetailScreen.kt:99、233-241 |
| 简介页 | 标题「简介」15sp Bold + 正文（空则「暂无简介」，4 行折叠，可「展开 / 收起」） | DetailScreen.kt:251-276 |
| 章节页 | `ChapterListHeader`「章节列表（N）」+ 右侧「正序 / 倒序」切换芯片；`ChapterButtonGrid` 每行 **4 格**，折叠 4 行，末格「展开」、展开后首末均为「收起」；CURRENT / READ / UNREAD 三态染色 | DetailScreen.kt:279-313；ChapterListHeader.kt:41-53；ChapterGrid.kt:25、50-95、40 |
| 评论页 | 居中图标 +「评论区」+「评论数据接入中，初版暂未开放」 | DetailScreen.kt:316-342 |
| 换源入口 | 有，但藏在书名 / 作者 / 来源三处点击后弹出的 `SourcePickerDialog`（标题「选择图源」/「查找其他源」），选源后带关键词跳搜索页；无独立「换源」按钮 | DetailScreen.kt:349-359 |
| 缺省态 | 「未找到该漫画」+「点击返回」 | DetailScreen.kt:68-78 |
| 跳转 | 阅读 → `reader/{comicId}/{chapterIndex}?page=`；换源 → 搜索页并注入图源+关键词 | MainActivity.kt:426-439；DetailScreen.kt:357-359 |
| 分栏形态（v2.1.3） | 路由 `detail/{comicId}?split={split}`：`split` 为空 → 整屏本页；`split` 为合法来源（推荐 / 分类 / 搜索 / 书架）且折叠屏展开态 → 本页渲染在 **右栏**，左栏为来源列表页（`SplitDetailScaffold`，左栏权重 0.44） | MainActivity.kt:589-640；SplitDetail.kt:72-108 |

---

## 7. 在线详情页 OnlineDetailScreen

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 顶部栏 | TopAppBar：返回箭头（「返回」）+「清空本漫画阅读记录」（DeleteSweep）+「下载」（Download） | OnlineDetailScreen.kt:184-211 |
| 封面 | `OnlineCover` 宽 **110.dp**，宽高比 **3:4** | OnlineDetailScreen.kt:252-257；OnlineComponents.kt:89 |
| 头部字段（自上而下） | 书名（19sp Bold，可点→选源）→ 作者（13sp，空则「未知作者」，可点→选源）→「来源：{图源名}」（12sp 主色，可点→选源）→「连载状态：{statusLabel}」→ 题材 `theme`（有值才显示）→「更新至：{updated}」（有值才显示）→「上次读到：章节 第 N 页」（有进度才显示） | OnlineDetailScreen.kt:261-333 |
| 操作按钮（顺序） | 横向等分 3 个：「继续阅读 / 开始阅读」（PlayArrow，主色）→「收藏 / 已收藏」（Favorite/FavoriteBorder）→「评论」（Comment，跳 `online_comments/...`），位于简介上方 | OnlineDetailScreen.kt:337-379（L346-376 三按钮）；MainActivity.kt:352-363 |
| 简介 | 标题「简介」15sp Bold + 正文 13sp（折叠，可「展开 / 收起」） | OnlineDetailScreen.kt:384-407 |
| 章节分组 | 分组数 >1 时出现横向 LazyRow 胶囊（分组名，选中主色） | OnlineDetailScreen.kt:411-438 |
| 站点限制提示 | notice 非空时展示原样说明 + 主色胶囊「在其它图源找这部漫画」+ 文字按钮「换源搜索（选图源后跳搜索页）」 | OnlineDetailScreen.kt:440-484 |
| 目录 / 章节列表 | `ChapterListHeader`「章节列表（N）」+「正序 / 倒序」，下拉；`ChapterButtonGrid` 4 列，折叠/展开，三态染色 | OnlineDetailScreen.kt:487-539；ChapterListHeader.kt:41-53；ChapterGrid.kt:25 |
| 章节空态 / 加载 | 加载中占位；「没有获取到章节」 | OnlineDetailScreen.kt:496-526 |
| 换源入口 | 有 3 处：①加载失败 StateHint 的次要按钮「换源搜索」（L226-233）；②notice 区「在其它图源找这部漫画」+「换源搜索（选图源后跳搜索页）」（L459-481）；③书名/作者/来源点击弹 `SourcePickerDialog`（L596-601） | 同左 |
| 评论入口 | 有，第三主按钮「评论」→ `online_comments/{sourceId}/{pathWord}?title=` | OnlineDetailScreen.kt:370-378；MainActivity.kt:352-363 |
| 弹窗 | 清空阅读记录确认框（「将清空《X》的阅读进度、已读章节标记与阅读历史条目…」确认 / 取消）；下载 Dialog | OnlineDetailScreen.kt:560-590 |
| 未收藏返回提示（v2.2.0 新增） | 从阅读界面返回本页时，若本书未收藏则弹 `AlertDialog`「《书名》还没有加入书架，是否收藏？」——「收藏」写入收藏并刷新按钮态 / 「暂不收藏」关闭；已收藏不弹，同一本书只提示一次 | OnlineDetailScreen.kt:130（说明）、176-190（`LifecycleEventObserver` + `ON_RESUME` + `consume`）、597-627（弹窗文案）；OnlineReaderScreen.kt:173-175（`backToDetail` 内 `mark`） |
| 无 TabRow | 在线详情页为单页 LazyColumn，没有「简介 / 章节 / 评论」Tab | OnlineDetailScreen.kt:245-539 |
| 分栏形态（v2.1.3） | 路由 `online_detail/{sourceId}/{pathWord}?split={split}`：`split` 为空 → 整屏本页；`split` 为合法来源且折叠屏展开态 → 本页渲染在 **右栏**，左栏为来源列表页；分栏内再跳转（notice 区换源、书名 / 作者 / 来源选源）沿用当前 `split`，仍在右栏内替换 | MainActivity.kt:479-540；SplitDetail.kt:72-108 |

---

## 8. 问 A：全局图源切换可达页面

| 页面 | 入口形态 | 位置 | 证据 |
|---|---|---|---|
| 推荐页 | 标题右侧下拉（SourceSwitcher，显示当前图源名 + KeyboardArrowDown，contentDescription「切换图源」） | 页头 | RecommendCategoryScreens.kt:1317-1319（调用）、1294-1328（PageHeader）、1332-1360（SourceSwitcher） |
| 分类页 | 同上（同一 PageHeader 组件） | 页头 | RecommendCategoryScreens.kt:900（PageHeader 调用）、1317-1319 |
| 搜索页 | 横向滚动的图源胶囊行（标签「图源」+ 每个启用图源一个胶囊，非下拉） | 搜索框下方 | DiscoverScreen.kt:225-258 |
| 本地详情页 | 点书名 / 作者 /「来源：本地漫画」弹出 SourcePickerDialog | 头部信息区 | DetailScreen.kt:140-172（点击设置 searchTerm）、349-359（弹窗） |
| 在线详情页 | ①加载失败「换源搜索」；②notice「在其它图源找这部漫画」/「换源搜索（选图源后跳搜索页）」；③点书名/作者/来源弹 SourcePickerDialog | 内容区 | OnlineDetailScreen.kt:226-233、459-481、596-601 |
| 书架页 | **无** | — | BookshelfScreen.kt 全文无相关控件 |
| 我的页 | **无**（只有「图源」菜单进入图源管理页） | — | ProfileScreen.kt:65-71 |

结论：图源切换在**推荐、分类、搜索、本地详情、在线详情** 5 个页面可达；书架页与我的页不可达。

## 9. 问 B：是否存在账号登录界面

不存在账号 / 用户登录界面。

- 「我的」页只有装饰性字母 G 圆形 + 应用名 + 版本号，无登录入口、无头像、无昵称、无用户 ID（ProfileScreen.kt:88-118）。
- 全工程与登录相关的唯一页面是图源登录页 `source_login/{sourceId}`（MainActivity.kt:286-287），即 `SourceLoginScreen`，用于图源站点的 Cookie / 账号登录，与 App 自身账号体系无关。
- 我的页 5 个菜单项中无「登录 / 账号 / 同步 / 会员」任何一项（ProfileScreen.kt:65-71）。
*（内容由AI生成，仅供参考）*

---

## 10. 双页模式（v2.1.0 新增，v2.1.2 由「折叠屏」改名）

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 设置入口 | 「我的 → 阅读设置」页内新增分组标题「双页模式」（v2.1.2 前为「折叠屏」），同一行三个选项：自动识别 / 始终开启 / 始终关闭，选中项为主色高亮 | `ui\screens\ReaderSettingsScreen.kt:243-252` |
| 三态语义 | 自动识别按窗口尺寸判断（等效宽度 ≥ 600dp 且宽高比 ≤ 1.25 视为展开）；始终开启强制双页（可用于平板 / 外屏验证）；始终关闭强制单页 | `data\FoldableLayout.kt:4-45` |
| 持久化 | `ReaderSettingsStore` 键 `KEY_FOLDABLE_MODE`，枚举非法值回落 AUTO；设置页与阅读器快捷面板共用同一状态 | `data\ReaderSettings.kt:125-126、163、233-236` |
| 双页渲染 | 左右分页模式下双页时左右各铺一页 + 中缝竖分割线；页码显示「起-止 / 总数」（如「1-2 / 46」） | `ui\screens\ReaderStage.kt:230-255、765-790` |
| 横向页自动识别与排屏（v2.1.16 新增，v2.1.17 / v2.1.19 两次重做） | 页图解码完成后按宽高比打标：**宽 > 高即横图**（`PageSpread.isLandscape(width, height)`，宽 / 高任一为 0 或负值按纵向处理），打标结果存入 `ReaderStage` 的 `landscapePages`（按章重置的 `BooleanArray`），由 `PageSpread.plan(pageCount, spreadColumns, stepPages, isLandscape)` 一次性规划整章槽位。**v2.1.19 排屏规则（现行）**：横图恒独占整屏、且**每页只落一个槽位**——起页是横图 → 该屏 1 页；起页是纵向图但其下一页是横图 → 该屏仍 1 页（只放这张纵页，横图留给下一屏独占）；末页只剩一页 → 1 页；其余 → 2 页。v2.1.17 的「纵向页 + 横图并排、该横图再独占重复一次」（同一横图连续出现在两屏）已整块撤销，因它正是双页模式左右两栏偶发同页的根因之一；`windowSize` / `sizeOf` / `screenOf` / `sizeFrom` / `sizeFromSlot` 均按现行规划给出，`goToPage`、切章、切单双页按 `screenOf(page)` 对齐并清零 `spreadOffset`；横图只在分页（左右翻页）模式生效，上下滚动模式不受影响 | `data\PageSpread.kt`（211 行）:21（`isLandscape`）、`37-52`（`windowSize`，横图恒独占）、`61-95`（`plan`）、`189-195`（`effectiveOffset`）、`197-207`（`pagesOfSlot`）；`ui\screens\ReaderStage.kt`（1,248 行）:255-267（`landscapePages` 与 `plan` 调用）、`290-293`（`pageSizeReporter` 回填 `isLandscape`）、`409`（页码锚定走 `effectiveOffset`）、`438-485`（`stepSinglePage`）、`870-885`（`SlotContent` 统一用 `effectiveOffset` / `pagesOfSlot`） |
| 横向页单测（v2.1.16 新增 13 例，v2.1.17 扩到 14 例，v2.1.19 扩到 17 例） | `PageSpreadTest.kt` 17 例（264 行）：`landscapeDetectionUsesWidthGreaterThanHeight`、`windowSizeKeepsVerticalPageWhenNextIsLandscape`、`singleColumnAlwaysOnePage`、`windowSizeHandlesBounds`、`planKeepsDualPageWhenNoLandscape`、`planGivesLandscapePageItsOwnScreen`、`planPairsVerticalPageWithLandscapeThenRepeatsItAlone`、`planLandsOnDedicatedScreenWhenLandscapeIsHalfOfPair`、`planCoversEveryPageAtLeastOnce`、`singleStepPlanKeepsOneSlotPerPage`、`sizeFromSlotRespectsOffsetAndLandscape`、`screenOfClampsOutOfRangePage`、`signatureChangesWithLandscapeLayout`、`pagesFromFollowsReadingOrder`（v2.1.17 新增 / 改名 3 例）；**v2.1.19 再新增 3 例**：`dualColumnsNeverShowSamePageWithinScreen`（双列同屏两栏页号必不相同）、`neighborScreensNeverSharePages`（相邻槽位页集合零交集，覆盖横图不再重复出现）、`singleStepOffsetOnlyAffectsOwnerScreen`（屏内单页偏移只作用于归属屏，其余槽位恒 0）；全量 `:app:testDebugUnitTest --rerun-tasks` 为 10 个测试类 / **110 例全通过**（failures=0 / errors=0 / skipped=0） | `app\src\test\java\com\gcomic\app\data\PageSpreadTest.kt:1-264` |
| 翻页步进（v2.1.15 恢复两页） | 每屏前进页数恢复 `FoldableLayout.stepPages(spreadStep, dualPage)`：双页排版 = 2（按屏前进，1-2 → 3-4）、单页排版 = 1；**点击左右 1/3 与左右滑动走整屏翻页，一次翻两页**（v2.1.19 起底栏「上一页 / 下一页」按钮已删除，整屏翻页入口只剩左右 1/3 点击与左右滑动）；另有 `spreadOffset`（0..stepPages-1）保存侧边按钮造成的屏内偏移，整屏翻页时保持不变（2-3 → 4-5 仍为两页），拖进度条 / 跳页（`goToPage`）与切章时归零，保证落点页为屏首页。单双页切换以当前页为锚点重建，不跳章节开头；**v2.1.16 起**每屏起页 / 页数改由 `PageSpread.plan` 统一给出，**v2.1.19 起**横图恒独占整屏、每页只落一个槽位，整屏步进按槽位依次推进，步进页数与侧边按钮单页步进语义不变；侧边按钮造成的屏内偏移记为 `spreadOffset` + 归属屏 `spreadOffsetScreen`，经 `effectiveOffset` 仅施加于归属屏且该槽位页数 > 1 时生效，单页槽位恒 0 | `ui\screens\ReaderStage.kt:280-288、409、438-485` |
| 手动翻页控件（底栏）**已于 v2.1.19 删除** | 原控制栏页码行右侧「上一页 / 下一页」两个 `TextButton`（整屏推进）与 `stepPage` 函数**整块移除**，理由：与 v2.1.13 起的左右侧常驻按钮功能重复、两套入口同屏冗余，且贴近底部手势区易误触。页码行只保留页码文本与进度条；翻页入口只留左右两侧 `SideTurnButton` 与左右 1/3 点击 / 左右滑动 | `ui\screens\ReaderStage.kt`（1,248 行，已无 `stepPage`；底栏仅剩目录 `TextButton`：L638） |
| 侧边翻页按钮（v2.1.13 新增） | 控制栏显示（`barsVisible = true`）时，屏幕**左右两侧竖直各贴一个 52×68dp 圆角半透明按钮**：左侧 `ArrowBack` + 「上一页」、右侧 `ArrowForward` + 「下一页」，分别 `align(Alignment.CenterStart)` / `align(Alignment.CenterEnd)`，进场 / 退场为左右横向滑入滑出；点击走 `stepSinglePage(±1)`，**v2.1.15 起单页 / 双页排版都只前进 / 后退 1 页**（双页下 2-3 → 3-4，仍在同一槽位时用 `spreadOffset` 让屏内画面后移一页），章首 / 章末继续按自动进相邻章 | `ui\screens\ReaderStage.kt:415-441`（`stepSinglePage`）、`646、654`（左右按钮绑定）、`1041-1068`（`SideTurnButton` 组件） |
| 音量键翻页（v2.2.0 新增） | 开关在「我的 → 阅读设置 → 在线阅读 → 音量键翻页」（`SettingsGroup("在线阅读")`，说明「音量上键下一页，音量下键上一页（不调整系统音量）」），默认关闭、键 `volume_key_turn`。开启后阅读页在 `DisposableEffect(volumeKeyTurn)` 把 `stepSinglePage` 登记到 `ReaderKeyBus.turnHandler`，离开或关闭即注销；`MainActivity.onKeyDown` 仅在 `repeatCount == 0` 且总线返回 `true` 时吞事件，否则交回系统 | ReaderSettingsScreen.kt:396-397、446-448；ReaderSettings.kt:96-97、164-170、200-202、321-331；ReaderStage.kt:488-496；ReaderKeyBus.kt:1-26；MainActivity.kt:154-163 |
| 长按放大与放大态平移（v2.2.0 新增） | `ZoomablePage` 未放大态 `withTimeoutOrNull(450L)` 判定长按：按住不动满 450ms 以按下点为锚点放大 `2f`；抬手（点击翻页）、位移（翻页 / 滚动）、落下第二指均判非长按并交还原手势；放大态单指拖动消费为平移、父级翻页与滚动不响应，缩回 1.0x 归零；双指捏合 1x–4x 保留 | ZoomablePage.kt:33、36、66-90 |
| 阅读设置新增两组（v2.2.0） | 「在线阅读」分组：预加载数量（0–5 章，默认 2）、音量键翻页（开关）；「关键词屏蔽」分组：屏蔽词管理入口（可查看列表、新增 / 删除、全选与多选删除），说明「命中屏蔽词（书名 / 作者 / 题材）的在线漫画将在搜索、推荐、分类与书架列表中隐藏」 | ReaderSettingsScreen.kt:396-448、453-462 |
| 顶栏「双页设置」已删除（v2.1.13） | 阅读页顶栏原有「双页设置」下拉（位于设置按钮左侧）整块移除，`spreadMenuVisible` 状态、`DropdownMenu` / `DropdownMenuItem`、`Check` 图标均不存在；顶栏只剩返回（`ArrowBack`）与设置（`Settings`）两个 `IconButton`。每屏展示方式改由快捷设置面板 / 「我的 → 阅读设置」的「双页模式」三态控制 | `ui\screens\ReaderStage.kt:540-585`（顶栏 `Row` 仅两个 `IconButton`）；`ui\screens\ReaderSettingsScreen.kt:243-252` |
| 上下滚动模式 | 不受折叠屏影响，始终单列连续滚动 | `ui\screens\ReaderStage.kt:230-232`（`!continuous` 才双页） |

---

## 11. 详情分栏（v2.1.3 新增，仅折叠屏展开态）

| 审查点 | 真实内容 | 证据 |
|---|---|---|
| 触发入口 | 推荐 / 分类 / 搜索 / 书架四处点书（含书架「历史」里的本地与在线条目）不再整屏跳详情，改为带 `split` 来源跳详情路由；四个 `onOpenComic` / `onComicClick` 调用点统一走 `onlineDetailRoute(...)` / `localDetailRoute(...)` | MainActivity.kt:166-176（两个路由拼接函数）、373、380、388、393、399、403、413 |
| 路由参数 | `online_detail/{sourceId}/{pathWord}?split={split}`、`detail/{comicId}?split={split}`；`split` 为可选查询参数，`navArgument("split")` 默认空串，空串 / 非法值 → 整屏详情（行为与改造前一致） | MainActivity.kt:478-487、588-596（路由与 `navArgument`）；分栏分支 493-529、601-635 |
| 分栏判定 | `@Composable rememberSplitLayoutEnabled(origin)` = 来源合法 && `FoldableLayout.splitEnabled(ReaderSettingsStore.foldableMode, screenWidthDp, screenHeightDp)`；内部复用阅读器双页的 `shouldUseDualPage`，因此受「双页模式」三态设置影响（始终关闭时分栏一并关闭） | SplitDetail.kt:55-60；`data\FoldableLayout.kt:51`（`shouldUseDualPage`）、`157`（`splitEnabled`） |
| 分栏容器 | `Row`：左栏 `weight(SPLIT_LIST_WEIGHT = 0.44f)` + 1dp 竖分隔线（`SPLIT_DIVIDER_WIDTH`，颜色 `Rdw.Line`）+ 右栏 `weight(1f - 0.44f)`；两栏各自 `fillMaxHeight` 独立滚动 | SplitDetail.kt:43-46、72-108 |
| 左栏列表 | `SplitListPane(origin, ...)` 按来源重建对应页面：`recommend` → `RecommendScreen`、`category` → `CategoryScreen`、`search` → `DiscoverScreen`、`bookshelf` → `BookshelfScreen`；通过 `CompositionLocalProvider(LocalCoverGridColumns provides FoldableLayout.SPLIT_PANE_COLUMNS)` 强制 **每行 2 本** | SplitDetail.kt:82、110-139；ui\components\FoldableCoverGrid.kt:15、27-33 |
| 左栏点击行为 | 左栏内点书**不导航**，直接替换右栏内容（`splitTarget` 状态：`SplitTarget.Online(sourceId, pathWord)` / `SplitTarget.Local(comicId)`），左栏自身列表位置与滚动不变，可在在线 ↔ 本地之间直接切换 | MainActivity.kt:495-524、602-631；SplitDetail.kt:37-40 |
| 右栏详情 | 在线用 `OnlineDetailScreen`、本地用 `DetailScreen`，与整屏时同一套内容（抽出 `onlineDetailContent` / `localDetailContent` 复用）；右栏内换源仍留在右栏 | MainActivity.kt:213-244、245-257、478-530、588-636 |
| 折叠（非展开）状态 | `splitEnabled` 返回 false，走原整屏详情；外屏 / 手机 / 竖屏窄窗口行为完全不变 | MainActivity.kt:493、601；`data\FoldableLayout.kt:157` |
| 返回与底导 | 详情路由不在 `tabRoutes` 内，故分栏时不渲染底部导航（`if (currentRoute in tabRoutes)`）；返回键走导航栈弹出，整体退出分栏回到整屏列表 | MainActivity.kt:262（BackHandler 仅在主页面启用）、659（底导渲染条件） |
| 列数口径 | `FoldableLayout.gridColumnsFor(widthDp, heightDp, splitPane)`：`splitPane = true` → 固定 `SPLIT_PANE_COLUMNS = 2`；`false` → 展开 4 / 非展开 3。列数仍只由 `FoldableLayout` 一处决定 | `data\FoldableLayout.kt:127、130、133、148-149`；测试 `app\src\test\java\com\gcomic\app\data\FoldableLayoutTest.kt`（`splitPaneAlwaysTwoColumns`、`splitEnabledOnlyWhenExpanded`） |
*（内容由AI生成，仅供参考）*
*（内容由AI生成，仅供参考）*
*（内容由AI生成，仅供参考）*
*（内容由AI生成，仅供参考）*

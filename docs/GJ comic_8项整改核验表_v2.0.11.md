---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: ac3ebe67ffe8a8064708131455fb4978_e0e830c7e1ee11f1913b525400393706
    ReservedCode1: Yy6oBL7LqYIYi0Qqf3y56aS0mRG1TDKXVmC+Ne+20mvSCJOG0Az40gLF3Qykb/f4K5zk9kIxzy+8mDQa8s0SUQAf4hnleZNSNVWZRNlXuPDBBfHvEdibtitPqnY+yfzqHMSJLMuK3PRpNgUh0OmSbow7NJ1Aa1W33jQjYi3HTCQyb89Lp+mxUSDHQ/k=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: ac3ebe67ffe8a8064708131455fb4978_e0e830c7e1ee11f1913b525400393706
    ReservedCode2: Yy6oBL7LqYIYi0Qqf3y56aS0mRG1TDKXVmC+Ne+20mvSCJOG0Az40gLF3Qykb/f4K5zk9kIxzy+8mDQa8s0SUQAf4hnleZNSNVWZRNlXuPDBBfHvEdibtitPqnY+yfzqHMSJLMuK3PRpNgUh0OmSbow7NJ1Aa1W33jQjYi3HTCQyb89Lp+mxUSDHQ/k=
---

# GJ comic 2.0.11 · 8 项整改逐项核验表

核验方式：源码检查 + 模拟器真机截图（emulator-5554，1080×2160）
核验版本：versionCode 81 / versionName 2.0.11

| # | 你提的问题 | 稿件要求 | 当前代码实现 | 截图实测 | 结论 |
|---|---|---|---|---|---|
| 1 | 书名绿条位置不对 | 书名下方无任何绿色装饰，绿竖条只出现在分区标题左侧 | BookshelfScreen 书名 Row 仅保留文字，注释明确"左侧无任何绿色装饰" | 书架页书名下无绿线 | 已改 |
| 2 | 封面渐变上要有字 | 封面底部渐变蒙版上叠白色章节小字 | OnlineComicCard / HistoryCard 均有 verticalGradient(0.55→1f) + 白字覆盖层 | 有阅读进度或最新章节时才出现，无数据的书不显示 | 已改（受数据触发） |
| 3 | 分类选项换样式 | 单行横滑胶囊，选中态绿描边绿字、非绿底填充 | FilterPanel 改 Row + horizontalScroll + TagChip；RdwChip 选中态本轮由"绿底白字"改为"白底+1dp绿描边+绿字" | 分类页筛选项单行横向，选中为绿框绿字 | 本轮修正 |
| 4 | 五页顶部 GJ comic 统一 | 顶栏左距 20dp、同基线的 GJ COMIC 字标 | 五页均走 RdwTopBar / RdwBrandMark | 书架 y161、我的 y82 等，字标存在且位置统一 | 已改 |
| 5 | 书架内容整体上移 | 标签行下方紧接封面，不留统计空行 | LazyVerticalGrid padding top 2dp，删除大标题占位 | 封面紧跟标签行 | 已改 |
| 6 | 「新」绿底样式参考定稿 | 66×8dp 直角绿条贴封面左上角（非圆角胶囊） | RdwUpdateTag 66×8dp 直角，绘制在卡片裁剪外的 TopStart | 仅当该书检查到更新时出现（测试书无更新故未显示） | 已改（受数据触发） |
| 7 | 我的页灰字版本号 | 页面底部灰色小字版本号 | ProfileScreen 底部 Text 取 BuildConfig.VERSION_NAME，灰色 | 底部显示 v2.0.11 | 已改 |
| 8 | 底导滚动收起且变窄 | 下滑隐藏、上滑恢复，高度收窄 | MainActivity 底导 46dp，滚动方向驱动收放 | 下滑收起 / 上滑恢复截图见历史附件 | 已改 |

## 本轮新发现并修正的偏差

- 书架分段标签原为「收藏 8 / 历史 0 / 最近更新 0」，把条数挂在了标签上；定稿稿件是纯文字「收藏 / 历史 / 最近更新」。已改为纯文字，条数不再外露。

## 两项"看起来没改"的原因（不是没改，是要有数据才显示）

1. 「新」绿条：只在书籍检测到新章节（hasUpdate=true）时绘制。空书架或已看过更新的书不会出现。
2. 封面渐变白字：文案取"观看至章节"或"更新至最新章节"，两者都为空时不绘制文字，只保留底部渐变压暗。

## 验证步骤

1. 卸载旧包，安装 `GJ comic_v2.0.11_release.apk`（versionName 2.0.11，设置页底部可核对）。
2. 书架页：标签应为纯文字三个；封面下方直接是封面卡片，没有统计空行。
3. 分类页：筛选项一行可横滑，选中为白底绿框绿字。
4. 我的页：底部灰字 v2.0.11，身份卡右侧绿点 ⓘ。
5. 书架上下滑动：底导收起/恢复。
*（内容由AI生成，仅供参考）*

# -*- coding: utf-8 -*-
"""把 0.4.0 抽奖动态流改动写入 readme.md 与 docs/DESIGN.md（幂等）。"""
import io
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def read(path):
    with io.open(path, "r", encoding="utf-8") as f:
        return f.read().replace("\r\n", "\n")


def write(path, text):
    with io.open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


README_ADD = """

## 0.4.0：抽奖改成「动态流」（不再手输 ID）

用户反馈「抽奖功能不是这样的，是类似动态的那种感觉」，所以把 0.2/0.3 的
**「输入动态 ID → 查一段纯文本」表单**整个换掉。

### 数据源换成动态流

旧链路用的 `api.vc.bilibili.com/lottery_svr/v1/lottery_svr/lottery_notice`
在 2026 年对真实动态 ID 也稳定返回 `code=-9999 服务系统错误`，接口已废弃。
B 站也没有公开的「抽奖广场」列表接口——抽奖本身是挂在**动态**上的。

现在走 `x/polymer/web-dynamic/v1/feed/all`（B 站动态流）：
带 `android_hd` appkey 签名 + `access_key` 实测 `code=0`、约 20 条/页，
含 `has_more` / `offset` 游标分页。从流里识别抽奖动态并解析成卡片，
这才是「像刷动态」的形态。

### 页面能力

| 项 | 实现 |
|---|---|
| 卡片 | UP 头像 / 昵称 / 时间 / 状态徽标 / 正文 / 配图 / 奖品 / 开奖时间 / 转发·评论·赞 |
| 交互 | 下拉刷新、上拉翻页、全部 / 进行中 / 已开奖 筛选、点卡片进详情 |
| 详情 | 完整正文、奖品、开奖信息、互动数、打开原动态（浏览器）、复制链接 |
| 补内容 | 本地缓存累积（离线可刷，上限 60 条）、右上角 `+` 手动加入并自动读剪贴板 |
| 只读 | 不自动转发 / 关注 / 参与，避免账号风控 |

### 需要如实说明的密度问题

抽奖动态在**关注流**里天然稀疏：实测连扫 5 页 101 条动态只有 2 条明确抽奖。
试过话题流 `feed/topic`（`topic_id=2976` 命中 0）、动态搜索（412 风控）、
`feed/all?type=lottery`（参数无效），都没有可用的「抽奖广场」源。
因此这里**不放假数据**：一次刷新连续扫 6 页、命中结果落本地缓存长期累积，
再提供手动加入兜底。列表内容多少取决于关注的 UP 主。

奖品与开奖时间由正文正则解析（`【奖品】`、`抽 N 位`、`X月X日开奖` 等），
状态按「恭喜 / 中奖名单 / 已开奖」判定，**以原动态为准**。

### 稳定性

延续 0.3.1 的教训：单条动态解析失败一律跳过，网络任务全部包在 try/catch 内，
异常只更新界面文案，不会冒泡到全局协程调度器导致启动卡死。
图片全部 `override` 小尺寸 + `PREFER_RGB_565` + 禁用磁盘缓存。
"""

DESIGN_ADD = """

---

## 14. 0.4.0：抽奖动态流（替换查询表单）

### 14.1 需求与判断

用户原话：「抽奖功能不是这样的，是类似动态的那种感觉」。
确认的方向是**抽奖动态流**：像刷动态一样一屏屏卡片，而不是输入 ID 查文本。

### 14.2 接口事实核查（2026-11-12，PC 侧带真实 android_hd 签名实测）

| 候选接口 | 结果 | 结论 |
|---|---|---|
| `lottery_svr/v1/lottery_svr/lottery_notice` 带真实动态 ID | `code=-9999` | 已废弃，不能做主链路 |
| `x/polymer/web-dynamic/v1/feed/all` 未登录 | `code=-101 账号未登录` | 需 access_key |
| `x/polymer/web-dynamic/v1/feed/all` 带 access_key | `code=0`，21 条，`has_more=true` | **可用，主数据源** |
| 同上，带完整 appkey 签名 | `code=0`，21 条 | 签名不破坏接口 |
| `dynamic_svr/v1/dynamic_svr/dynamic_new` | `code=4100000` | 需登录，已弃用 |
| `x/web-interface/search/type?search_type=dynamic` | HTTP 412 | 风控，不可用 |
| `x/polymer/web-dynamic/v1/feed/space` | HTTP 412 | 风控，不可用 |
| `x/polymer/web-dynamic/v1/feed/topic?topic_id=2976` | `code=0` 20 条，抽奖命中 0 | 非抽奖话题，不可用 |
| `feed/all?type=lottery` | 与 `all` 返回相同 21 条 | type 参数无效 |

补充：`lottery_notice` 被文档记为「动态抽奖详情」，但对
`business_id=1`、`1269750649510166532`、`1269743077512183833`
均返回 `-9999`，不是参数问题。

### 14.3 实现

1. `model/LotteryCard.java`：卡片数据 + JSON 序列化（本地缓存）。
2. `api/LotteryApi.java` 重写：
   - `loadPage(offset, pageBudget)` 连续扫多页 `feed/all`，显式补 `access_key`
     （0.3.1 起 `BiliAppSign` 在 `mid=0` 半损坏登录态下不注入 token，
     这里单独补上，不影响其他接口）。
   - `parseCard(item)` 从 `modules.module_author` / `module_dynamic` /
     `module_stat` / `orig` 提取作者、正文、配图、互动数；
     识别 `ADDITIONAL_TYPE_LOTTERY` 或抽奖关键词；
     正则解析奖品、开奖时间、状态。
   - 本地缓存 `wjbili_lottery_cache`（上限 60）、手动条目 `wjbili_lottery_manual`。
3. `adapter/LotteryCardAdapter.java` + `res/layout/cell_lottery.xml`：动态风格卡片。
4. `LotteryActivity` 重写为 RecyclerView + SwipeRefreshLayout：
   下拉刷新 / 上拉加载 / 三态筛选 / 点进详情 / `+` 加入（读剪贴板预填）/ 长按删除手动条目。
5. `LotteryDetailActivity` + `activity_lottery_detail.xml`：只读详情 + 打开原动态 + 复制链接。
6. Manifest label 改「抽奖动态」，新增详情 Activity；版本号 0.4.0。

### 14.4 已知边界

- 关注流抽奖密度低（5 页 101 条 → 2 条），无公开抽奖广场接口，
  故不做假数据；靠 6 页扫描 + 本地缓存累积 + 手动加入保证「有内容」。
- 奖品 / 开奖时间来自正文解析，非官方结构化字段，以原动态为准。
- 未登录时 `feed/all` 返回 `-101`，界面提示登录并保留本地缓存。
- 真机待验证：`feed/all` 在真机网络环境下是否被风控返回 HTML；
  若发生，界面会显示明确错误并保留缓存，不会卡死。
"""


def main():
    # readme
    p = os.path.join(ROOT, "readme.md")
    s = read(p)
    if "## 0.4.0：抽奖改成「动态流」" not in s:
        write(p, s.rstrip("\n") + "\n" + README_ADD)
        print("readme.md: added 0.4.0 section")
    else:
        print("readme.md: already up to date")

    # DESIGN
    p = os.path.join(ROOT, "docs", "DESIGN.md")
    s = read(p)
    if "## 14. 0.4.0：抽奖动态流" not in s:
        write(p, s.rstrip("\n") + "\n" + DESIGN_ADD)
        print("docs/DESIGN.md: added section 14")
    else:
        print("docs/DESIGN.md: already up to date")


if __name__ == "__main__":
    main()

# -*- coding: utf-8 -*-
"""追加 0.3.1 热修复说明。"""
import os

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))

readme_add = '''

## 0.3.1 热修复：反复启动卡在欢迎页

**现象**：冷启动能进首页，但用一会儿后从桌面再点图标，界面永远停在「欢迎使用 哔哩终端」
黑屏；进程存活、无 FATAL、无 ANR，`am force-stop` 后重启又恢复正常（真机实测）。

**根因**：`CenterThreadPool` 用 `CoroutineScope(Dispatchers.IO)` 作为全局单例，且没有
`SupervisorJob`。任何子协程的未捕获异常都会取消整个 scope，之后所有 `launch` 的任务被
静默丢弃——`SplashActivity` 的首页跳转任务恰好跑在这个 scope 里，于是永远不执行。

**连带问题**：`x/player/playurl` 偶发返回 HTML 风控页时，`NetWorkUtil.getJson` 重试 3 次后
返回 `code=-1000` 的 errorJson；`PlayerApi.getVideo` 不做 `code`/`data` 校验直接
`getJSONArray("durl")`，抛 `JSONException`，正是污染协程 scope 的典型来源。

修改：

| 文件 | 处理 |
|---|---|
| `SplashActivity` | bilimiao 模式下跳转改走**主线程**，完全不依赖后台调度器；菜单首项解析独立成 `resolveFirstActivity()`，兼容旧 `menu_sort` 里的 `live`/`dynamic` 残留；`startActivity` 全 `Throwable` 兜底到推荐页 |
| `CenterThreadPool` | 协程体包 `try/catch(Throwable)` 收敛为日志；调度失败时回退裸线程，单个任务失败不再拖垮全局 scope |
| `BiliAppSign` | `mid=0` 视为未登录，不再注入半损坏的 `access_key`（对齐 `ApiHelper.createParams`） |
| `NetWorkUtil.appHeaders` | 未登录不带旧版 web Cookie，避免与 `android_hd` 身份混用触发风控；HTML 响应打印前 240 字符便于定位风控页/劫持页 |
| `BiliAppFallback` | 严格模式下 `-1000/-1001/-1002` 网络错误直接抛明确 `IOException`，不再把 errorJson 交给上层解包 |
| `PlayerApi.getVideo` | 校验 `code`/`data`/`durl`/清晰度表，缺任一都抛可读的 `IOException`，由 `MsgUtil.err` 显示网络错误提示 |

诊断：`adb logcat -s wjbili-pool` 看后台任务异常；`adb logcat -d | grep HTML` 看风控页片段。
`install-to-device.bat` 已加入「不杀进程、从桌面二次启动」的回归检查，期望焦点是
`RecommendActivity`/`MenuActivity` 而不是 `SplashActivity`。
'''

design_add = '''

---

## 13. 0.3.1：启动可靠性与取流容错

### 13.1 故障链

```
点视频 -> playurl 返回 HTML（风控/劫持）
       -> NetWorkUtil 重试 3 次后返回 code=-1000 errorJson
       -> PlayerApi.getVideo 直接 getJSONArray("durl") 抛 JSONException
       -> 某个协程未捕获异常 -> 全局 CoroutineScope 被取消（无 SupervisorJob）
       -> 之后从桌面点图标，SplashActivity 的跳转 launch 被静默丢弃
       -> 永远停在欢迎页；force-stop 重建进程后恢复
```

### 13.2 修复原则

启动路径**不允许**依赖任何可能失效的全局状态。bilimiao 模式启动阶段没有网络请求，
`goHome()` 直接在主线程完成；`resolveFirstActivity()` 对 `menu_sort` 中已删除的菜单项
逐个跳过，并对所有 `Throwable` 兜底到 `RecommendActivity`。非 bilimiao 模式的原版
Cookie 刷新链保留在 `legacyStartup()` 后台执行，但异常同样收敛。

`CenterThreadPool.run` 现在把业务异常收敛为 `Log.e(TAG, ...)`，并在调度失败时回退裸线程，
使全局 scope 不会因单个任务失败而失效。

### 13.3 登录态清理

设备从 0.1.0/0.2.0 升级后可能残留 `access_key` 但 `mid=0`。bilimiao 的 `createParams`
在此时不注入任何令牌；本版对齐该行为，并且未登录时不发送旧 web Cookie。这不删除用户数据，
重新扫码登录后 `mid` 写入即自动恢复完整登录态。

### 13.4 待真机确认

- 二次启动不再卡欢迎页（脚本已内置回归检查）。
- 点视频取流失败时是否显示「网络错误」而不是黑屏/崩溃。
- HTML 响应片段具体内容，用于判断是 B 站风控还是网络劫持；若是风控，后续可在同一
  `android_hd` 身份下增加备用 host/参数重试，不引入 web 身份。
'''

for name, add in [('readme.md', readme_add), ('docs/DESIGN.md', design_add)]:
    p = os.path.join(ROOT, name)
    s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
    marker = next(l for l in add.split('\n') if l.startswith('## '))
    if marker in s:
        print(name, 'already updated, skip')
        continue
    open(p, 'w', encoding='utf-8', newline='\n').write(s.rstrip('\n') + '\n' + add)
    print(name, 'updated (+%d chars)' % len(add))

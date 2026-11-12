# -*- coding: utf-8 -*-
"""wjbili 0.3.1 热修复：启动卡死 + 播放取流异常 + HTML 风控诊断。"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
J = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'com', 'RobinNotBad', 'BiliClient')


def rw(rel, edits):
    p = os.path.join(J, rel) if not rel.startswith('app') else os.path.join(ROOT, rel)
    s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
    for a, b in edits:
        n = s.count(a)
        print('%-42s hits=%d  %s' % (rel, n, a.strip().split('\n')[0][:52]))
        if n != 1:
            print('!!! UNEXPECTED HIT COUNT, ABORT')
            sys.exit(2)
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


# ---- 1) 签名层：mid=0 视为未登录，不注入半损坏的 access_key ----
rw('api/BiliAppSign.java', [(
'''        TokenStore store = tokenStore;
        if (store != null) {
            String ak = store.accessKey();
            if (ak != null && !ak.isEmpty()) {
                p.put("access_key", ak);
                String mid = store.mid();
                if (mid != null && !mid.isEmpty() && !p.containsKey("mid")) {
                    p.put("mid", mid);
                }
            }
        }''',
'''        TokenStore store = tokenStore;
        if (store != null) {
            // 对齐 ApiHelper.createParams：未登录不注入 access_key/mid。
            // 旧版本升级后可能残留 access_key 但 mid=0，这种半损坏登录态会被风控，
            // 表现为 playurl 等敏感接口返回 HTML 验证页而不是 JSON。
            String mid = store.mid();
            boolean loggedIn = mid != null && !mid.isEmpty() && !"0".equals(mid);
            if (loggedIn) {
                String ak = store.accessKey();
                if (ak != null && !ak.isEmpty()) p.put("access_key", ak);
                if (!p.containsKey("mid")) p.put("mid", mid);
            }
        }''')])


# ---- 2) 请求头：未登录不带旧版 web Cookie；HTML 响应打印片段用于诊断 ----
rw('util/NetWorkUtil.java', [
(
'''        long mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0);
        if (mid != 0) {
            h.add("x-bili-mid");
            h.add(String.valueOf(mid));
        }
        String cookie = BiliAuth.cookie();
        if (!cookie.isEmpty()) {
            h.add("Cookie");
            h.add(cookie);
        }''',
'''        long mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0);
        if (mid != 0) {
            h.add("x-bili-mid");
            h.add(String.valueOf(mid));
            // wjbili 0.3.1：未登录时不要带旧版 web Cookie（SESSDATA 等残留），
            // 它与 android_hd appkey 身份混用会触发 B 站风控返回 HTML 页面。
            String cookie = BiliAuth.cookie();
            if (!cookie.isEmpty()) {
                h.add("Cookie");
                h.add(cookie);
            }
        }'''),
(
'''                        Logu.e("收到HTML页面而不是JSON数据，重试 " + (retryCount + 1) + "/" + maxRetries + ": " + url);''',
'''                        Logu.e("收到HTML页面而不是JSON数据，重试 " + (retryCount + 1) + "/" + maxRetries + ": " + url);
                        // wjbili 0.3.1：打印响应片段，区分 B 站风控页 / 运营商劫持 / 网关错误页。
                        Logu.e("HTML片段: " + responseText.substring(0, Math.min(240, responseText.length())));''')])


# ---- 3) 统一取数层：严格模式下把网络失败转成明确 IOException ----
rw('api/BiliAppFallback.java', [(
'''        if (app.optInt("code", -1) != 0 || app.isNull("data")) {
            Log.w(TAG, "手机端接口未返回有效数据 code=" + app.optInt("code", -1)
                    + " msg=" + app.optString("message") + " -> " + pathOnly(url));
            if (SharedPreferencesUtil.getBoolean(FALLBACK_KEY, false)) {
                Log.w(TAG, "已开启兼容开关，换回 web 身份重试：" + pathOnly(url));
                return webHeaders == null ? NetWorkUtil.getJson(url) : NetWorkUtil.getJson(url, webHeaders);
            }
            // 严格模式：保持手机端身份，把原始错误交给上层显示，绝不静默切换身份。
        }''',
'''        if (app.optInt("code", -1) != 0 || app.isNull("data")) {
            int code = app.optInt("code", -1);
            String msg = app.optString("message");
            Log.w(TAG, "手机端接口未返回有效数据 code=" + code + " msg=" + msg + " -> " + pathOnly(url));
            if (SharedPreferencesUtil.getBoolean(FALLBACK_KEY, false)) {
                Log.w(TAG, "已开启兼容开关，换回 web 身份重试：" + pathOnly(url));
                return webHeaders == null ? NetWorkUtil.getJson(url) : NetWorkUtil.getJson(url, webHeaders);
            }
            // 严格模式：保持手机端身份，绝不静默切换。NetWorkUtil 的自定义网络错误码
            // (-1000/-1001/-1002) 直接抛 IOException，避免上层对着 errorJson 取
            // data/durl 时抛 JSONException，进而污染全局协程调度器。
            if (code == -1000 || code == -1001 || code == -1002) {
                throw new IOException("手机端取数失败 code=" + code + " " + msg + " -> " + pathOnly(url));
            }
        }''')])


# ---- 4) 播放取流：完整校验 code/data/durl 与清晰度表 ----
p = os.path.join(J, 'api', 'PlayerApi.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
start = s.index('    public static void getVideo(PlayerData playerData, boolean download)')
end = s.index('    /**', start)
seg = s[start:end]
pairs = [
(
'''        JSONObject body = BiliAppFallback.get(url, NetWorkUtil.webHeaders);
        JSONObject data = body.getJSONObject("data");
        JSONArray durl = data.getJSONArray("durl");
        JSONObject video_url = durl.getJSONObject(0);''',
'''        JSONObject body = BiliAppFallback.get(url, NetWorkUtil.webHeaders);
        int code = body.optInt("code", -1);
        if (code != 0) {
            throw new IOException("取流失败 code=" + code + " " + body.optString("message"));
        }
        JSONObject data = body.optJSONObject("data");
        if (data == null) throw new IOException("取流失败：响应缺少 data");
        JSONArray durl = data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) {
            throw new IOException("取流失败：该稿件没有 MP4 直链（可能仅提供 DASH）");
        }
        JSONObject video_url = durl.getJSONObject(0);'''),
(
'''        JSONArray accept_description = data.getJSONArray("accept_description");
        JSONArray accept_quality = data.getJSONArray("accept_quality");
        String[] qnStrList = new String[accept_description.length()];
        int[] qnValueList = new int[accept_description.length()];
        for (int i = 0; i < qnStrList.length; i++) {
            qnStrList[i] = accept_description.optString(i);
            qnValueList[i] = accept_quality.optInt(i);
        }
        Logu.d("qn_str", Arrays.toString(qnStrList));
        Logu.d("qn_val", Arrays.toString(qnValueList));
        playerData.qnStrList = qnStrList;
        playerData.qnValueList = qnValueList;''',
'''        // 部分稿件 / 风控响应不返回清晰度表，用默认单档兜底，避免 JSONException。
        JSONArray accept_description = data.optJSONArray("accept_description");
        JSONArray accept_quality = data.optJSONArray("accept_quality");
        if (accept_description == null || accept_quality == null) {
            playerData.qnStrList = new String[]{"默认"};
            playerData.qnValueList = new int[]{playerData.qn};
        } else {
            String[] qnStrList = new String[accept_description.length()];
            int[] qnValueList = new int[accept_description.length()];
            for (int i = 0; i < qnStrList.length; i++) {
                qnStrList[i] = accept_description.optString(i);
                qnValueList[i] = accept_quality.optInt(i);
            }
            Logu.d("qn_str", Arrays.toString(qnStrList));
            Logu.d("qn_val", Arrays.toString(qnValueList));
            playerData.qnStrList = qnStrList;
            playerData.qnValueList = qnValueList;
        }''')]
for a, b in pairs:
    n = seg.count(a)
    print('%-42s hits=%d  %s' % ('PlayerApi.getVideo', n, a.strip().split('\n')[0][:52]))
    if n != 1:
        sys.exit(2)
    seg = seg.replace(a, b)
s = s[:start] + seg + s[end:]
open(p, 'w', encoding='utf-8', newline='\n').write(s)


# ---- 5) 版本号 ----
p = os.path.join(ROOT, 'app', 'build.gradle')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
a = '        versionCode 3\n        versionName "0.3.0-wjbili"'
print('%-42s hits=%d' % ('build.gradle version', s.count(a)))
if s.count(a) != 1:
    sys.exit(2)
s = s.replace(a, '        versionCode 4\n        versionName "0.3.1-wjbili"')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

print('ALL OK')

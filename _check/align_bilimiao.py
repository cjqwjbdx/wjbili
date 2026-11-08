# -*- coding: utf-8 -*-
"""把 wjbili 的登录/请求层严格对齐 bilimiao2 的 android_hd 体系。带命中校验。"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
J = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'com', 'RobinNotBad', 'BiliClient')
R = os.path.join(ROOT, 'app', 'src', 'main', 'res')
hits = []


def rw(rel, transform):
    p = os.path.join(ROOT, rel)
    s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
    out = transform(s)
    if out != s:
        open(p, 'w', encoding='utf-8', newline='\n').write(out)
    return out != s


def sub(s, old, new, tag, count=1):
    n = s.count(old)
    if n != count:
        hits.append('FAIL %s expected=%d actual=%d' % (tag, count, n))
        return s
    hits.append('OK   %s (%d)' % (tag, n))
    return s.replace(old, new)


# ---------------------------------------------------------------- 1. UA 注入
p = os.path.join(J, 'api', 'BiliAppSign.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old = '''    public static final String USER_AGENT =
            "Mozilla/5.0 BiliDroid/1.45.0 (bbcallen@gmail.com) os/android "
                    + "mobi_app/android_hd build/1450000 channel/bili innerVer/1450000 network/2";
'''
new = '''    public static final String USER_AGENT =
            "Mozilla/5.0 BiliDroid/1.45.0 (bbcallen@gmail.com) os/android "
                    + "mobi_app/android_hd build/1450000 channel/bili innerVer/1450000 network/2";

    /** 完整 BiliDroid UA，对齐 ApiHelper.USER_AGENT 的 model / osVer 段。 */
    public static String userAgent(String model, String osVer) {
        return "Mozilla/5.0 BiliDroid/" + VERSION + " (bbcallen@gmail.com) os/android"
                + " model/" + (model == null || model.isEmpty() ? "wjbili" : model)
                + " mobi_app/" + MOBI_APP + " build/" + BUILD
                + " channel/bili innerVer/" + BUILD
                + " osVer/" + (osVer == null || osVer.isEmpty() ? "5.1" : osVer)
                + " network/2";
    }
'''
s = sub(s, old, new, 'BiliAppSign.userAgent')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- 2. 请求头
p = os.path.join(J, 'util', 'NetWorkUtil.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old = '''    public static ArrayList<String> appHeaders() {
        ArrayList<String> h = new ArrayList<>();
        h.add("User-Agent");
        h.add(BiliAppSign.USER_AGENT);
        h.add("Referer");
        h.add("https://www.bilibili.com/");
        h.add("APP-KEY");
        h.add(BiliAppSign.APP_KEY_NAME);
        h.add("env");
        h.add("prod");
        String ak = SharedPreferencesUtil.getString(SharedPreferencesUtil.access_key, "");
        if (ak != null && !ak.isEmpty()) {
            h.add("x-bili-mid");
            h.add(String.valueOf(SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)));
        }
        return h;
    }
'''
new = '''    /** 对齐 bilimiao MiaoHttp.buildRequest()：UA / Referer / APP-KEY / env / buvid / x-bili-mid / Cookie。 */
    public static ArrayList<String> appHeaders() {
        ArrayList<String> h = new ArrayList<>();
        h.add("User-Agent");
        h.add(BiliAppSign.userAgent(Build.MODEL, Build.VERSION.RELEASE));
        h.add("Referer");
        h.add("https://www.bilibili.com/");
        h.add("APP-KEY");
        h.add(BiliAppSign.APP_KEY_NAME);
        h.add("env");
        h.add("prod");
        h.add("buvid");
        h.add(BiliAuth.buvid());
        long mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0);
        if (mid != 0) {
            h.add("x-bili-mid");
            h.add(String.valueOf(mid));
        }
        String cookie = BiliAuth.cookie();
        if (!cookie.isEmpty()) {
            h.add("Cookie");
            h.add(cookie);
        }
        return h;
    }
'''
s = sub(s, old, new, 'NetWorkUtil.appHeaders')
# 补 import
if 'import com.RobinNotBad.BiliClient.api.BiliAuth;' not in s:
    s = sub(s, 'import com.RobinNotBad.BiliClient.api.BiliAppSign;',
            'import com.RobinNotBad.BiliClient.api.BiliAppSign;\nimport com.RobinNotBad.BiliClient.api.BiliAuth;',
            'NetWorkUtil import BiliAuth')
else:
    hits.append('SKIP NetWorkUtil import BiliAuth (already present)')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- 3. 严格身份取数层
p = os.path.join(J, 'api', 'BiliAppFallback.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old_block = s[s.index('    private static JSONObject getInternal'):s.index('    /** 自有服务器')]
new_block = '''    private static JSONObject getInternal(String url, ArrayList<String> webHeaders)
            throws IOException, JSONException {
        boolean appMode = SharedPreferencesUtil.getBoolean(SWITCH_KEY, true);
        if (!appMode) {
            // 显式关闭时才使用原版 web WBI/Cookie 身份（排障用）。
            return webHeaders == null ? NetWorkUtil.getJson(url) : NetWorkUtil.getJson(url, webHeaders);
        }
        if (!isBiliApi(url)) {
            // 自有服务器（api.biliterminal.cn 等）不能套 B 站 appkey 签名。
            return webHeaders == null ? NetWorkUtil.getJson(url) : NetWorkUtil.getJson(url, webHeaders);
        }
        Log.i(TAG, "bilimiao " + BiliAppSign.APP_KEY_NAME + "/" + BiliAppSign.APP_KEY
                + " build/" + BiliAppSign.BUILD + " -> " + pathOnly(url));
        JSONObject app = BiliAppApi.webViaApp(url);
        if (app == null) {
            throw new IOException("手机端接口返回空响应：" + pathOnly(url));
        }
        if (app.optInt("code", -1) != 0 || app.isNull("data")) {
            Log.w(TAG, "手机端接口未返回有效数据 code=" + app.optInt("code", -1)
                    + " msg=" + app.optString("message") + " -> " + pathOnly(url));
            if (SharedPreferencesUtil.getBoolean(FALLBACK_KEY, false)) {
                Log.w(TAG, "已开启兼容开关，换回 web 身份重试：" + pathOnly(url));
                return webHeaders == null ? NetWorkUtil.getJson(url) : NetWorkUtil.getJson(url, webHeaders);
            }
            // 严格模式：保持手机端身份，把原始错误交给上层显示，绝不静默切换身份。
        }
        return app;
    }

'''
s = sub(s, old_block, new_block, 'BiliAppFallback.getInternal')
s = sub(s, '    private static final String SWITCH_KEY = "wjbili_app_api";',
        '    private static final String SWITCH_KEY = "wjbili_app_api";\n'
        '    private static final String FALLBACK_KEY = "wjbili_allow_web_fallback";',
        'BiliAppFallback FALLBACK_KEY')
s = sub(s, '''    /** 自有服务器（api.biliterminal.cn）等不能套 B 站 appkey 签名。 */
    private static boolean isBiliApi(String url) {
        return url != null && (url.contains("bilibili.com")
                || url.contains("biliapi.net") || url.contains("biliapi.com"));
    }
''', '''    /** 只有 B 站自有域名才套 appkey 签名；第三方代理/自有服务器保持原样。 */
    private static boolean isBiliApi(String url) {
        return url != null && url.contains("bilibili.com");
    }
''', 'BiliAppFallback.isBiliApi')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- 4. 二维码成功分支
p = os.path.join(J, 'activity', 'settings', 'login', 'QRLoginFragment.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old = '''                        case 0:
                            this.cancel();
                            CenterThreadPool.runOnUiThread(() -> scanStat.setText("正在处理登录……"));
                            // 手机端身份：只保存 access_key / refresh_token / mid，不再依赖 Cookie 与 csrf
                            JSONObject data = loginJson.getJSONObject("data");
                            SharedPreferencesUtil.putString(SharedPreferencesUtil.access_key, data.getString("access_token"));
                            SharedPreferencesUtil.putString(SharedPreferencesUtil.refresh_token, data.getString("refresh_token"));
                            SharedPreferencesUtil.putLong(SharedPreferencesUtil.mid, data.getLong("mid"));
                            SharedPreferencesUtil.putBoolean(SharedPreferencesUtil.cookie_refresh, false);

                            InstanceActivity instance = BiliTerminal.getInstanceActivityOnTop();
                            if (instance != null && !instance.isDestroyed()) instance.finish();

                            NetWorkUtil.refreshHeaders();

                            LoginApi.requestSSOs();

                            startActivity(new Intent(requireContext(), SplashActivity.class));

                            if (isAdded()) requireActivity().finish();
                            break;
'''
new = '''                        case 0:
                            this.cancel();
                            // LoginApi 已按 bilimiao 的 LoginInfo 统一落盘 token_info + cookie_info。
                            CenterThreadPool.runOnUiThread(() -> scanStat.setText("登录成功，正在进入……"));
                            LoginApi.requestSSOs();

                            InstanceActivity instance = BiliTerminal.getInstanceActivityOnTop();
                            if (instance != null && !instance.isDestroyed()) instance.finish();

                            startActivity(new Intent(requireContext(), SplashActivity.class));

                            if (isAdded()) requireActivity().finish();
                            break;
'''
s = sub(s, old, new, 'QRLoginFragment success branch')
# 清理不再使用的 import
s = sub(s, 'import com.RobinNotBad.BiliClient.util.NetWorkUtil;\n', '', 'QRLoginFragment drop NetWorkUtil import')
s = sub(s, 'import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;\n', '', 'QRLoginFragment drop SP import')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- 5. 设置入口
p = os.path.join(J, 'activity', 'settings', 'SettingMainActivity.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old = '''            //查看登录信息
            MaterialCardView login_cookie = findViewById(R.id.login_cookie);
            login_cookie.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SpecialLoginActivity.class);
                intent.putExtra("login", false);
                startActivity(intent);
            });

            //登录
            MaterialCardView login = findViewById(R.id.login);
            if (SharedPreferencesUtil.getLong("mid", 0) == 0) {
                login_cookie.setVisibility(View.GONE);
                login.setVisibility(View.VISIBLE);
                login.setOnClickListener(view -> {
                    Intent intent = new Intent();
                    if (Build.VERSION.SDK_INT >= 19)
                        intent.setClass(this, LoginActivity.class);   //去扫码登录页面
                    else {
                        intent.setClass(this, SpecialLoginActivity.class);   //4.4以下系统去特殊登录页面
                        intent.putExtra("login", true);
                    }
                    startActivity(intent);
                });
            }
'''
new = '''            // bilimiao 登录入口：二维码 / 密码 / 短信，均为同一个 android_hd 身份
            MaterialCardView login_cookie = findViewById(R.id.login_cookie);
            login_cookie.setOnClickListener(view -> startActivity(new Intent(this, LoginActivity.class)));

            //登录
            MaterialCardView login = findViewById(R.id.login);
            if (SharedPreferencesUtil.getLong("mid", 0) == 0) {
                login_cookie.setVisibility(View.GONE);
                login.setVisibility(View.VISIBLE);
                login.setOnClickListener(view -> startActivity(new Intent(this, LoginActivity.class)));
            }
'''
s = sub(s, old, new, 'SettingMainActivity login entries')
if 'import com.RobinNotBad.BiliClient.activity.settings.login.SpecialLoginActivity;' in s:
    s = sub(s, 'import com.RobinNotBad.BiliClient.activity.settings.login.SpecialLoginActivity;\n',
            '', 'SettingMainActivity drop SpecialLogin import')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- 6. 实验室说明
p = os.path.join(J, 'activity', 'settings', 'SettingLaboratoryActivity.java')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old = '''                add(new SettingSection("switch", "手机端 API 通道（android_hd）", "wjbili_app_api",
                        "当前身份：appkey dfca71928277209b / build 1450000 / BiliDroid 1.45.0。"
                                + "所有 B 站读请求默认带手机客户端签名，失败自动回落 web。"
                                + "真机可用 adb logcat -s wjbili-api 查看调用记录；被风控时可关闭此项", "true"));
'''
new = '''                add(new SettingSection("switch", "严格 bilimiao 身份（android_hd）", "wjbili_app_api",
                        "appkey dfca71928277209b / build 1450000 / BiliDroid 1.45.0。"
                                + "登录为 bilimiao 同款 passport 二维码/密码/短信，"
                                + "所有 B 站读请求与登录共用同一身份，不再静默回落 web。"
                                + "adb logcat -s wjbili-api 可查看调用记录", "true"));
                add(new SettingSection("switch", "允许回落到 web 身份", "wjbili_allow_web_fallback",
                        "默认关闭。开启后手机端接口报错时会换回 web Cookie 身份重试，"
                                + "此时不再是纯 bilimiao 模式，仅在排障时使用", "false"));
'''
s = sub(s, old, new, 'SettingLaboratoryActivity text')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- 7. Manifest / 版本
p = os.path.join(ROOT, 'app', 'src', 'main', 'AndroidManifest.xml')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
s = sub(s, '''            android:name=".activity.settings.login.SpecialLoginActivity"
            android:exported="true"
            android:label="特殊登录"''', '''            android:name=".activity.settings.login.SpecialLoginActivity"
            android:exported="true"
            android:label="账号登录"''', 'AndroidManifest label')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

p = os.path.join(ROOT, 'app', 'build.gradle')
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
s = sub(s, '        versionCode 2\n        versionName "0.2.0-wjbili"',
        '        versionCode 3\n        versionName "0.3.0-wjbili"', 'build.gradle version')
open(p, 'w', encoding='utf-8', newline='\n').write(s)

print('\n'.join(hits))
if any(h.startswith('FAIL') for h in hits):
    sys.exit(1)
print('\nALL OK')

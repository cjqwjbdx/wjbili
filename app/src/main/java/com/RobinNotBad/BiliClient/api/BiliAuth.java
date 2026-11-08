package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;
import java.util.UUID;

/**
 * bilimiao2 {@code BilimiaoCommCore} 的登录态移植（GPL-3.0）。
 *
 * <p>bilimiao 把所有登录方式（二维码 / 密码 / 短信 / H5）统一收敛成一份 LoginInfo：
 * {@code token_info{access_token,refresh_token,mid}} + {@code cookie_info{cookies[]}} + sso，
 * 之后 REST 请求由 {@code ApiHelper.createParams()} 把 access_token 以 {@code access_key}
 * 参数注入、{@code MiaoHttp} 把 cookie 以 Cookie 头注入。
 *
 * <p>本类在 wjbili 里承担同一职责：稳定 buvid、统一落盘登录态、提供 Cookie。
 * 与 bilimiao 的差别只是存储介质（wjbili 用 SharedPreferences，bilimiao 用 AES 加密文件）。
 */
public final class BiliAuth {

    private static final String KEY_BUVID = "wjbili_buvid";

    private BiliAuth() {
    }

    /** 对齐 ApiHelper.getUUID()：去掉横线的 32 位小写 UUID。 */
    public static String uuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** 对齐 ApiHelper.generateBuvid()：XY + 35 位大写十六进制，持久化，全应用唯一。 */
    public static String buvid() {
        String v = SharedPreferencesUtil.getString(KEY_BUVID, "");
        if (v == null || v.isEmpty()) {
            String raw = (uuid() + uuid()).toUpperCase(Locale.US);
            v = "XY" + raw.substring(0, Math.min(35, raw.length()));
            SharedPreferencesUtil.putString(KEY_BUVID, v);
        }
        return v;
    }

    /** bilimiao 中同名方法，供 MiaoHttp 的 Cookie 头使用。 */
    public static String cookie() {
        String c = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "");
        return c == null ? "" : c;
    }

    public static boolean isLogin() {
        return SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0;
    }

    /**
     * 保存 bilimiao 登录接口返回的 data。
     *
     * <p>兼容三种返回形状：
     * <ul>
     *   <li>二维码 poll：顶层 access_token/mid/refresh_token + token_info + cookie_info</li>
     *   <li>密码登录：token_info + cookie_info + sso</li>
     *   <li>短信登录：同密码登录</li>
     * </ul>
     * cookie_info 里的 cookies 会拼成标准 Cookie 串写入，同时抽出 bili_jct 作为 csrf。
     *
     * @return 是否成功解析出 access_key 与 mid
     */
    public static boolean saveLoginInfo(JSONObject data) throws JSONException {
        if (data == null) {
            return false;
        }
        JSONObject token = data.optJSONObject("token_info");
        if (token == null) {
            token = data;
        }
        String ak = firstNonEmpty(token.optString("access_token", ""),
                data.optString("access_token", ""));
        String refresh = firstNonEmpty(token.optString("refresh_token", ""),
                data.optString("refresh_token", ""));
        long mid = token.optLong("mid", 0);
        if (mid == 0) {
            mid = data.optLong("mid", 0);
        }
        if (ak.isEmpty() || mid == 0) {
            return false;
        }

        SharedPreferencesUtil.putString(SharedPreferencesUtil.access_key, ak);
        SharedPreferencesUtil.putString(SharedPreferencesUtil.refresh_token, refresh);
        SharedPreferencesUtil.putLong(SharedPreferencesUtil.mid, mid);

        JSONObject cookieInfo = data.optJSONObject("cookie_info");
        if (cookieInfo != null) {
            JSONArray cookies = cookieInfo.optJSONArray("cookies");
            if (cookies != null) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < cookies.length(); i++) {
                    JSONObject c = cookies.optJSONObject(i);
                    if (c == null) {
                        continue;
                    }
                    String name = c.optString("name", "");
                    String value = c.optString("value", "");
                    if (name.isEmpty()) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append("; ");
                    }
                    sb.append(name).append('=').append(value);
                    if ("bili_jct".equals(name)) {
                        SharedPreferencesUtil.putString(SharedPreferencesUtil.csrf, value);
                    }
                    if ("DedeUserID".equals(name)) {
                        try {
                            SharedPreferencesUtil.putLong(SharedPreferencesUtil.mid,
                                    Long.parseLong(value));
                        } catch (NumberFormatException ignored) {
                            // 保留 token_info 里的 mid
                        }
                    }
                }
                if (sb.length() > 0) {
                    SharedPreferencesUtil.putString(SharedPreferencesUtil.cookies, sb.toString());
                }
            }
        }

        // 手机端 access_key 体系不使用原版的 Cookie 刷新 / SSO 跨域写 Cookie 流程。
        SharedPreferencesUtil.putBoolean(SharedPreferencesUtil.cookie_refresh, false);
        SharedPreferencesUtil.putBoolean(SharedPreferencesUtil.setup, true);
        NetWorkUtil.refreshHeaders();
        return true;
    }

    /** 退出登录：清空 token 与 cookie，保留 buvid（设备标识不应随账号变化）。 */
    public static void clear() {
        SharedPreferencesUtil.putString(SharedPreferencesUtil.access_key, "");
        SharedPreferencesUtil.putString(SharedPreferencesUtil.refresh_token, "");
        SharedPreferencesUtil.putString(SharedPreferencesUtil.cookies, "");
        SharedPreferencesUtil.putString(SharedPreferencesUtil.csrf, "");
        SharedPreferencesUtil.putLong(SharedPreferencesUtil.mid, 0);
        NetWorkUtil.refreshHeaders();
    }

    private static String firstNonEmpty(String a, String b) {
        return (a != null && !a.isEmpty()) ? a : (b == null ? "" : b);
    }
}

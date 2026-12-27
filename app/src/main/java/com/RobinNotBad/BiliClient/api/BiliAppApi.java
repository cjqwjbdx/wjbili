package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.BiliRsa;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * bilimiao2 的 REST 接口集合（android_hd 客户端身份，GPL-3.0）。
 *
 * <p>身份层完全对齐 {@code network/ApiHelper.kt}：所有请求经
 * {@link BiliAppSign#buildParams} 注入 appkey / build / mobi_app / statistics /
 * c_locale / s_locale / ts / access_key / mid 并重算 sign；请求头由
 * {@link NetWorkUtil#appHeaders()} 对齐 {@code network/MiaoHttp.kt}。
 *
 * <p>登录接口逐条对齐 {@code apis/AuthApi.kt}：
 * <ul>
 *   <li>二维码：{@code /x/passport-tv-login/qrcode/auth_code} + {@code /qrcode/poll}
 *       （bilimiao 原样使用，客户端标识 android_hd）</li>
 *   <li>密码：{@code /x/passport-login/web/key} + {@code /x/passport-login/oauth2/login}</li>
 *   <li>短信：{@code /x/passport-login/sms/send} + {@code /x/passport-login/login/sms}</li>
 * </ul>
 * 三种方式拿到的都是同一份 {@code LoginInfo}，统一交给 {@link BiliAuth#saveLoginInfo} 落盘。
 *
 * <p>注意：B 站没有「纯手机版 /x/v2/account 扫码登录」接口；bilimiao 源码
 * {@code ApiHelper.kt:27} 明确写着「APP 版的 APP_KEY 无法使用二维码登录，
 * 现统一使用 HD 版的 APP_KEY」。所以登录与取数必须共用这一对 appkey。
 */
public final class BiliAppApi {

    public static final String APP_BASE = "https://app.bilibili.com";
    public static final String API_BASE = "https://api.bilibili.com";
    public static final String PASSPORT = "https://passport.bilibili.com/";
    public static final String PASSPORT_QR_BASE = PASSPORT + "x/passport-tv-login/qrcode/";
    public static final String PASSPORT_LOGIN_BASE = PASSPORT + "x/passport-login/";

    /** 默认清晰度：360P（16）。512 MB 设备不要上 720P 以上。 */
    public static final int DEFAULT_QN = 16;

    private BiliAppApi() {
    }

    // ---------------------------------------------------------------- 播放地址

    /**
     * UGC 视频取单文件 MP4 直链（fnval=1），交给外置播放器。
     * 相比 DASH 不需要音视频分离合并，也不占用 ijkplayer 的 native 解码内存。
     */
    public static String getMp4Url(String aid, String cid, int qn) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("avid", aid);
        p.put("cid", cid);
        p.put("qn", String.valueOf(qn <= 0 ? DEFAULT_QN : qn));
        p.put("fnval", "1");       // 1 = 单文件 MP4（bilimiao BiliPalyUrlHelper.kt:285）
        p.put("fnver", "0");
        p.put("fourk", "0");
        p.put("force_host", "2");  // 强制 https CDN
        p.put("otype", "json");

        JSONObject root = getJson(BiliAppSign.url(API_BASE + "/x/player/playurl", p));
        requireCodeZero(root, "playurl");
        JSONObject data = root.optJSONObject("data");
        JSONArray durl = data == null ? null : data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) {
            throw new IOException("fnval=1 未返回 durl（该稿件可能只提供 DASH）");
        }
        return durl.getJSONObject(0).getString("url");
    }

    /** 番剧取单文件 MP4 直链。pgc 接口返回体可能是 result 或 data，做兼容。 */
    public static String getBangumiMp4Url(String epId, int qn) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("ep_id", epId);
        p.put("module", "bangumi");
        p.put("season_type", "1");
        p.put("device", "android");
        p.put("mobi_app", "android");
        p.put("qn", String.valueOf(qn <= 0 ? DEFAULT_QN : qn));
        p.put("fnval", "1");
        p.put("fnver", "0");
        p.put("fourk", "0");
        p.put("force_host", "2");
        p.put("otype", "json");

        JSONObject root = getJson(BiliAppSign.url(API_BASE + "/pgc/player/api/playurl", p));
        requireCodeZero(root, "pgc/playurl");
        JSONObject data = root.optJSONObject("result");
        if (data == null) {
            data = root.optJSONObject("data");
        }
        JSONArray durl = data == null ? null : data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) {
            throw new IOException("番剧 playurl 未返回 durl");
        }
        return durl.getJSONObject(0).getString("url");
    }

    // ---------------------------------------------------------------- 移动端业务接口

    /** 对齐 BiliApiService.biliApp("x/v2/view")：返回结构与 web 端不同，供后续迁移使用。 */
    public static JSONObject getAppView(String aid) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("aid", aid);
        return getJson(BiliAppSign.url(APP_BASE + "/x/v2/view", p));
    }

    /** 对齐 BiliApiService.biliApp("x/v2/feed/index")：bilimiao 首页推荐专有路径。 */
    public static JSONObject feedIndex(int idx, String pull) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("idx", String.valueOf(idx));
        if (pull != null && !pull.isEmpty()) {
            p.put("pull", pull);
        }
        return getJson(BiliAppSign.url(APP_BASE + "/x/v2/feed/index", p));
    }

    /** 对齐 BiliApiService.biliApp("x/v2/account/mine")：登录后取账号信息。 */
    public static JSONObject accountMine() throws IOException, JSONException {
        return getJson(BiliAppSign.url(APP_BASE + "/x/v2/account/mine", null));
    }

    /** app.bilibili.com/x/v2/search：字段名需真机核对，先作为迁移示例。 */
    public static JSONObject search(String keyword, int page) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("keyword", keyword);
        p.put("page", String.valueOf(page));
        p.put("from_source", "app_search");
        return getJson(BiliAppSign.url(APP_BASE + "/x/v2/search", p));
    }

    /**
     * 以 android_hd 身份请求一个已有的 B 站 URL（路径与返回结构不变）。
     * 对齐 bilimiao 的 {@code BiliApiService.createUrl()}：给 URL 追加 createParams 签名串。
     */
    public static JSONObject webViaApp(String existingUrl) throws IOException, JSONException {
        return getJson(BiliAppSign.signExistingUrl(existingUrl));
    }

    // ---------------------------------------------------------------- 二维码登录
    // 对齐 AuthApi.kt:304-334。路径名含 passport-tv-login 是 B 站给 HD/大屏客户端
    // 用的扫码接口，bilimiao 原样使用；客户端身份是 android_hd 而非 TV 固件。

    public static final class QrTicket {
        public final String authCode;
        public final String qrUrl;
        /** bilimiao 用 getBilibiliBuvid() 作为 local_id，同一设备保持稳定。 */
        public final String localId;

        QrTicket(String authCode, String qrUrl, String localId) {
            this.authCode = authCode;
            this.qrUrl = qrUrl;
            this.localId = localId;
        }
    }

    /** POST 裸 URL（不带 query 签名），formBody 带完整 createParams，header APP-KEY=android_hd。 */
    public static QrTicket requestAuthCode() throws IOException, JSONException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("local_id", BiliAuth.buvid());
        form.put("login_session_id", BiliAuth.uuid());
        form.put("spm_id", "from_spmid");

        JSONObject root = postJson(PASSPORT_QR_BASE + "auth_code", BiliAppSign.form(form));
        requireCodeZero(root, "qrcode/auth_code");
        JSONObject data = root.getJSONObject("data");
        return new QrTicket(data.getString("auth_code"), data.getString("url"), BiliAuth.buvid());
    }

    /**
     * 轮询扫码状态。对齐 AuthApi.kt:327：URL 带一套默认公共参数签名，
     * formBody 再带一套业务参数签名。
     *
     * @return 原始 JSON。code：86039 未扫 / 86090 已扫待确认 / 86038 失效 / 0 成功
     */
    public static JSONObject poll(String authCode, String localId) throws IOException, JSONException {
        String url = BiliAppSign.url(PASSPORT_QR_BASE + "poll", null);
        Map<String, String> form = new LinkedHashMap<>();
        form.put("local_id", localId == null ? BiliAuth.buvid() : localId);
        form.put("auth_code", authCode);
        return postJson(url, BiliAppSign.form(form));
    }

    // ---------------------------------------------------------------- 密码登录
    // 对齐 AuthApi.kt:73-127 + RSAUtil.kt。

    /** 取 RSA 公钥与盐，对齐 AuthApi.webKey()。 */
    public static JSONObject webKey() throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("disable_rcmd", "0");
        p.put("local_id", BiliAuth.buvid());
        return getJson(BiliAppSign.url(PASSPORT + "x/passport-login/web/key", p));
    }

    /**
     * 用户名/邮箱/手机号 + 密码登录，对齐 AuthApi.oauth2Login()。
     * 返回原始 JSON：data.token_info 存在即登录成功；data.url 含 tmp_token 表示需要二次验证；
     * {@code code=-105} 表示需要极验人机验证，data.url 带有 gee_gt / gee_challenge / recaptcha_token。
     */
    public static JSONObject passwordLogin(String username, String password) throws Exception {
        return passwordLogin(username, password, null);
    }

    /**
     * 带极验验证码的密码登录，对齐 AuthApi.oauth2Login(username, passport, key, rhash, geeChallenge,
     * geeSeccode, geeValidate, recaptchaToken)。
     *
     * @param captcha 为 null 时走无验证码登录；否则取 gee_gt / gee_challenge / gee_validate / gee_seccode /
     *                recaptcha_token（由 {@link com.RobinNotBad.BiliClient.activity.settings.login.GeetestActivity}
     *                回调得到）
     */
    public static JSONObject passwordLogin(String username, String password, JSONObject captcha) throws Exception {
        JSONObject keyRoot = webKey();
        requireCodeZero(keyRoot, "passport-login/web/key");
        JSONObject keyData = keyRoot.optJSONObject("data");
        if (keyData == null) {
            throw new IOException("web/key 未返回 data");
        }
        String encrypted = BiliRsa.password(password,
                keyData.getString("key"), keyData.getString("hash"));

        Map<String, String> form = new LinkedHashMap<>();
        form.put("disable_rcmd", "0");
        form.put("local_id", BiliAuth.buvid());
        form.put("username", username);
        form.put("password", encrypted);
        if (captcha != null) {
            // 对齐 bilimiao2 AuthApi.kt oauth2Login(带验证码)：gee_type=10 + 四项验证参数
            form.put("gee_type", "10");
            form.put("gee_challenge", captcha.optString("gee_challenge", ""));
            form.put("gee_seccode", captcha.optString("gee_seccode", ""));
            form.put("gee_validate", captcha.optString("gee_validate", ""));
            form.put("recaptcha_token", captcha.optString("recaptcha_token", ""));
        }
        return postJson(PASSPORT_LOGIN_BASE + "oauth2/login", BiliAppSign.form(form));
    }

    // ---------------------------------------------------------------- 短信登录
    // 对齐 AuthApi.kt:245-301。

    /** 发送短信验证码。返回 data.captcha_key 供 smsLogin 使用。 */
    public static JSONObject smsLoginSend(String cid, String tel) throws IOException, JSONException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("cid", cid);
        form.put("tel", tel);
        form.put("local_id", BiliAuth.buvid());
        return postJson(PASSPORT_LOGIN_BASE + "sms/send", BiliAppSign.form(form));
    }

    /** 短信验证码登录。password 字段是随机 16 位串的 RSA 密文（bilimiao 同款）。 */
    public static JSONObject smsLogin(String cid, String tel, String code, String captchaKey)
            throws Exception {
        JSONObject keyRoot = webKey();
        requireCodeZero(keyRoot, "passport-login/web/key");
        JSONObject keyData = keyRoot.optJSONObject("data");
        if (keyData == null) {
            throw new IOException("web/key 未返回 data");
        }
        String random = BiliAuth.uuid().substring(0, 16);
        String encrypted = BiliRsa.encrypt(random, keyData.getString("key"));

        Map<String, String> form = new LinkedHashMap<>();
        form.put("cid", cid);
        form.put("tel", tel);
        form.put("code", code);
        form.put("captcha_key", captchaKey == null ? "" : captchaKey);
        form.put("local_id", BiliAuth.buvid());
        form.put("password", encrypted);
        return postJson(PASSPORT_LOGIN_BASE + "login/sms", BiliAppSign.form(form));
    }

    /** access_key 过期续期，对齐 AuthApi.refreshToken()（bilimiao 中暂未调用）。 */
    public static JSONObject refreshToken(String refreshToken) throws IOException, JSONException {
        String url = BiliAppSign.url(PASSPORT + "api/oauth2/refreshToken", null);
        Map<String, String> form = new LinkedHashMap<>();
        form.put("refresh_token", refreshToken);
        return postJson(url, BiliAppSign.form(form));
    }

    // ---------------------------------------------------------------- 内部工具

    private static JSONObject getJson(String url) throws IOException, JSONException {
        ArrayList<String> headers = NetWorkUtil.appHeaders();
        return NetWorkUtil.getJson(url, headers);
    }

    private static JSONObject postJson(String url, String form) throws IOException, JSONException {
        ArrayList<String> headers = NetWorkUtil.appHeaders();
        try (Response response = NetWorkUtil.post(url, form, headers)) {
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("空响应体: " + url);
            }
            return new JSONObject(body.string());
        }
    }

    private static void requireCodeZero(JSONObject root, String tag) throws IOException {
        int code = root.optInt("code", -1);
        if (code != 0) {
            throw new IOException(tag + " 返回 code=" + code + " msg=" + root.optString("message"));
        }
    }
}

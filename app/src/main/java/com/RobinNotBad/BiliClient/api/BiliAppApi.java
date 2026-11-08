package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 手机客户端（android_hd）REST 接口集合。
 *
 * <p>与 {@code ConfInfoApi.signWBI / Cookie 体系} 完全独立，所有请求经
 * {@link BiliAppSign} 注入 appkey 公共参数并签名，请求头走
 * {@link NetWorkUtil#appHeaders()}。
 *
 * <p>移植参考：bilimiao2 的 {@code apis/{AuthApi, PlayerAPI, VideoAPI}.kt}
 * 与 {@code network/{ApiHelper, MiaoHttp}.kt}（GPL-3.0）。
 *
 * <p>本轮只把「登录 + 取流 + 详情/搜索」切到手机端身份；其余 api/* 类暂时
 * 继续走 web WBI 身份，两套并存，保证增量迁移期间工程可编译。
 */
public final class BiliAppApi {

    public static final String APP_BASE = "https://app.bilibili.com";
    public static final String API_BASE = "https://api.bilibili.com";
    public static final String TV_QR_BASE = "https://passport.bilibili.com/x/passport-tv-login/qrcode/";

    /** 默认清晰度：360P（16）。512 MB 设备不要上 720P 以上。 */
    public static final int DEFAULT_QN = 16;

    private BiliAppApi() {
    }

    // ---------------------------------------------------------------- 播放地址

    /**
     * UGC 视频取单文件 MP4 直链（fnval=1），交给外置播放器。
     * 相比 DASH 不需要音视频分离合并，也不占用 ijkplayer 的 native 解码内存。
     *
     * @return durl[0].url；接口报错或没有 durl 时抛 IOException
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

    /**
     * 番剧取单文件 MP4 直链。pgc 接口返回体可能是 result 或 data，做兼容。
     */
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

    /** app.bilibili.com/x/v2/view：注意返回结构与 web 端 x/web-interface/view 不同。 */
    public static JSONObject getAppView(String aid) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("aid", aid);
        JSONObject root = getJson(BiliAppSign.url(APP_BASE + "/x/v2/view", p));
        requireCodeZero(root, "x/v2/view");
        return root;
    }

    /** app.bilibili.com/x/v2/search：字段名需真机核对，先作为迁移示例。 */
    public static JSONObject search(String keyword, int page) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("keyword", keyword);
        p.put("page", String.valueOf(page));
        p.put("from_source", "app_search");
        JSONObject root = getJson(BiliAppSign.url(APP_BASE + "/x/v2/search", p));
        requireCodeZero(root, "x/v2/search");
        return root;
    }

    /**
     * 以手机客户端身份请求一个原版 web 接口（路径与返回结构都不变）。
     * 用于搜索 / 推荐 / 详情等尚未重写 Model 的接口增量迁移。
     */
    public static JSONObject webViaApp(String existingUrl) throws IOException, JSONException {
        return getJson(BiliAppSign.signExistingUrl(existingUrl));
    }

    // ---------------------------------------------------------------- TV 扫码登录

    public static final class QrTicket {
        public final String authCode;
        public final String qrUrl;
        public final String localId;

        QrTicket(String authCode, String qrUrl, String localId) {
            this.authCode = authCode;
            this.qrUrl = qrUrl;
            this.localId = localId;
        }
    }

    /**
     * 申请 TV 扫码二维码。对齐 AuthApi.kt:310：
     * POST 裸 URL（不带 query 签名），formBody 带完整 createParams，header APP-KEY=android_hd。
     *
     * @param buvid 设备本地 id；传空时生成一个稳定的随机值
     */
    public static QrTicket requestAuthCode(String buvid) throws IOException, JSONException {
        String localId = (buvid == null || buvid.isEmpty()) ? UUID.randomUUID().toString() : buvid;
        Map<String, String> form = new LinkedHashMap<>();
        form.put("local_id", localId);
        form.put("login_session_id", UUID.randomUUID().toString());
        form.put("spm_id", "from_spmid");

        JSONObject root = postJson(TV_QR_BASE + "auth_code", BiliAppSign.form(form));
        requireCodeZero(root, "qrcode/auth_code");
        JSONObject data = root.getJSONObject("data");
        return new QrTicket(data.getString("auth_code"), data.getString("url"), localId);
    }

    /**
     * 轮询扫码状态。对齐 AuthApi.kt:327：
     * URL 本身带一套默认公共参数签名，formBody 再带一套业务参数签名。
     *
     * @return 原始 JSON。常见 code：86039 未扫 / 86090 已扫待确认 / 86038 失效 / 0 成功
     *         （成功时 data 内含 mid、access_token、refresh_token、expires_in）
     */
    public static JSONObject poll(String authCode, String localId) throws IOException, JSONException {
        String url = BiliAppSign.url(TV_QR_BASE + "poll", null);
        Map<String, String> form = new LinkedHashMap<>();
        form.put("local_id", localId == null ? "" : localId);
        form.put("auth_code", authCode);
        return postJson(url, BiliAppSign.form(form));
    }

    /** access_key 过期续期（passport oauth2）。 */
    public static JSONObject refreshToken(String refreshToken) throws IOException, JSONException {
        String url = BiliAppSign.url("https://passport.bilibili.com/api/oauth2/refreshToken", null);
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

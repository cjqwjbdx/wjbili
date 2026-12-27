package com.RobinNotBad.BiliClient.api;

import android.text.TextUtils;
import android.util.Log;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * wjbili 0.6.0：自动抽奖的「写操作」接口（关注 / 点赞 / 转发 / 评论）。
 *
 * <p>不再有任何界面入口：{@link com.RobinNotBad.BiliClient.util.AutoLotteryManager} 扫描动态流
 * 识别到抽奖动态后，按正文要求调用这里。
 *
 * <p>两套身份按接口选择（与项目现状一致）：
 * <ul>
 *   <li>关注、评论：android_hd appkey 签名 + access_key（对齐 bilimiao2 UserRelationApi.modify / CommentApi.add）；</li>
 *   <li>点赞、转发：动态相关新接口只认 Web Cookie（SESSDATA + bili_jct），走 {@link NetWorkUtil#postJson} /
 *       {@link NetWorkUtil#post}，csrf 取登录后落盘的 {@link SharedPreferencesUtil#csrf}。</li>
 * </ul>
 * 所有方法都不抛异常给调用方，统一返回 {@link Result}，由管理器记录日志与去重。
 */
public final class AutoLotteryApi {

    private static final String TAG = "wjbili-autolottery";

    private AutoLotteryApi() {
    }

    public static final class Result {
        public final int code;
        public final String message;

        public Result(int code, String message) {
            this.code = code;
            this.message = message == null ? "" : message;
        }

        public boolean ok() {
            return code == 0;
        }

        @Override
        public String toString() {
            return ok() ? "ok" : (code + (TextUtils.isEmpty(message) ? "" : " " + message));
        }
    }

    private static String csrf() {
        String csrf = SharedPreferencesUtil.getString(SharedPreferencesUtil.csrf, "");
        if (!TextUtils.isEmpty(csrf)) return csrf;
        // 兼容旧登录态：从 cookie 串里抠 bili_jct
        String cookie = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "");
        for (String kv : cookie.split(";")) {
            String t = kv.trim();
            if (t.startsWith("bili_jct=")) return t.substring("bili_jct=".length());
        }
        return "";
    }

    private static long myMid() {
        return SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0);
    }

    /** android_hd 签名通道：所有参数进 form，由 BiliAppSign.form 统一加 appkey/ts/sign/access_key。 */
    private static Result appPost(String baseUrl, Map<String, String> fields) {
        try {
            Map<String, String> f = new LinkedHashMap<>();
            if (fields != null) f.putAll(fields);
            String url = BiliAppSign.url(baseUrl, null);
            String body = BiliAppSign.form(f);
            try (Response resp = NetWorkUtil.post(url, body, NetWorkUtil.appHeaders())) {
                return parse(resp);
            }
        } catch (Throwable t) {
            Log.w(TAG, "appPost " + baseUrl + " failed", t);
            return new Result(-1, String.valueOf(t.getMessage()));
        }
    }

    /** Web Cookie + csrf 通道：JSON body。 */
    private static Result webPostJson(String url, JSONObject body) {
        try {
            try (Response resp = NetWorkUtil.postJson(url, body.toString())) {
                return parse(resp);
            }
        } catch (Throwable t) {
            Log.w(TAG, "webPostJson " + url + " failed", t);
            return new Result(-1, String.valueOf(t.getMessage()));
        }
    }

    /** Web Cookie + csrf 通道：表单 body。 */
    private static Result webPostForm(String url, Map<String, String> fields) {
        try {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : fields.entrySet()) {
                if (sb.length() > 0) sb.append('&');
                sb.append(URLEncoder.encode(e.getKey(), "UTF-8"))
                        .append('=')
                        .append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), "UTF-8"));
            }
            try (Response resp = NetWorkUtil.post(url, sb.toString())) {
                return parse(resp);
            }
        } catch (Throwable t) {
            Log.w(TAG, "webPostForm " + url + " failed", t);
            return new Result(-1, String.valueOf(t.getMessage()));
        }
    }

    private static Result parse(Response resp) throws IOException, JSONException {
        if (resp == null) return new Result(-1, "无响应");
        ResponseBody rb = resp.body();
        if (rb == null) return new Result(-1, "空响应");
        String text = rb.string();
        try {
            JSONObject root = new JSONObject(text);
            int code = root.optInt("code", -1);
            String msg = root.optString("message", "");
            if (TextUtils.isEmpty(msg) || "0".equals(msg)) msg = root.optString("msg", "");
            return new Result(code, msg);
        } catch (JSONException e) {
            String preview = text.length() > 80 ? text.substring(0, 80) : text;
            return new Result(-2, "响应不是 JSON: " + preview.replace('\n', ' '));
        }
    }

    // ------------------------------------------------------------------ 四个动作

    /**
     * 关注 UP 主（x/relation/modify，appkey 签名）。
     * 已经关注时 B 站返回 22014，视为成功。
     */
    public static Result follow(long mid) {
        if (mid <= 0) return new Result(-1, "UP 主 mid 无效");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("fid", String.valueOf(mid));
        form.put("act", "1");
        form.put("re_src", "11");
        Result r = appPost("https://api.bilibili.com/x/relation/modify", form);
        if (r.code == 22014) return new Result(0, "已关注");
        return r;
    }

    /**
     * 给动态点赞（新接口 x/dynamic/feed/dyn/thumb，JSON body + csrf）。
     * 失败时再试一次旧的 vc 接口。
     */
    public static Result like(long dynamicId) {
        String csrf = csrf();
        if (dynamicId <= 0) return new Result(-1, "动态 ID 无效");
        Result r = new Result(-1, "未执行");
        if (TextUtils.isEmpty(csrf)) {
            return new Result(-1, "缺少 csrf（请重新登录以刷新 bili_jct）");
        }
        try {
            JSONObject body = new JSONObject()
                    .put("dyn_id_str", String.valueOf(dynamicId))
                    .put("up", 1)
                    .put("spmid", "333.1369.0.0")
                    .put("from_spmid", "333.999.0.0");
            r = webPostJson("https://api.bilibili.com/x/dynamic/feed/dyn/thumb?csrf=" + URLEncoder.encode(csrf, "UTF-8"), body);
        } catch (Throwable ignored) {
        }
        if (r.ok()) return r;

        Map<String, String> form = new LinkedHashMap<>();
        form.put("uid", String.valueOf(myMid()));
        form.put("dynamic_id", String.valueOf(dynamicId));
        form.put("up", "1");
        form.put("csrf", csrf);
        form.put("csrf_token", csrf);
        Result old = webPostForm("https://api.vc.bilibili.com/dynamic_like/v1/dynamic_like/thumb", form);
        return old.ok() ? old : r;
    }

    /**
     * 转发动态（x/dynamic/feed/create/dyn?csrf=，JSON body，结构对齐 0.1.0 DynamicApi.relayDynamic）。
     * 失败时再试一次旧的 vc dynamic_repost 接口。
     */
    public static Result repost(long dynamicId, String content) {
        String csrf = csrf();
        if (dynamicId <= 0) return new Result(-1, "动态 ID 无效");
        if (TextUtils.isEmpty(csrf)) {
            return new Result(-1, "缺少 csrf（请重新登录以刷新 bili_jct）");
        }
        String text = TextUtils.isEmpty(content) ? "转发动态" : content;
        Result r = new Result(-1, "未执行");
        try {
            JSONObject contentObj = new JSONObject().put("raw_text", text).put("type", 1).put("biz_id", "");
            JSONObject dynReq = new JSONObject()
                    .put("content", new JSONObject().put("contents", new org.json.JSONArray().put(contentObj)))
                    .put("scene", 4)
                    .put("meta", new JSONObject().put("app_meta", new JSONObject()
                            .put("from", "create.dynamic.web")
                            .put("mobi_app", "web")))
                    .put("web_repost_src", new JSONObject().put("dyn_id_str", String.valueOf(dynamicId)));
            JSONObject body = new JSONObject().put("dyn_req", dynReq);
            r = webPostJson("https://api.bilibili.com/x/dynamic/feed/create/dyn?csrf=" + URLEncoder.encode(csrf, "UTF-8"), body);
        } catch (Throwable ignored) {
        }
        if (r.ok()) return r;

        Map<String, String> form = new LinkedHashMap<>();
        form.put("uid", String.valueOf(myMid()));
        form.put("dynamic_id", String.valueOf(dynamicId));
        form.put("content", text);
        form.put("at_uids", "");
        form.put("ctrl", "[]");
        form.put("csrf_token", csrf);
        Result old = webPostForm("https://api.vc.bilibili.com/dynamic_repost/v1/dynamic_repost/repost", form);
        return old.ok() ? old : r;
    }

    /** 评论动态（x/v2/reply/add，type=17，appkey 签名 + access_key，对齐 bilimiao2 CommentApi.add）。 */
    public static Result comment(long dynamicId, String content) {
        if (dynamicId <= 0) return new Result(-1, "动态 ID 无效");
        if (TextUtils.isEmpty(content)) return new Result(-1, "评论内容为空");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("type", "17");
        form.put("oid", String.valueOf(dynamicId));
        form.put("message", content);
        form.put("plat", "2");
        return appPost("https://api.bilibili.com/x/v2/reply/add", form);
    }
}
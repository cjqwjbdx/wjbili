package com.RobinNotBad.BiliClient.api;

import android.util.Log;

import com.RobinNotBad.BiliClient.util.Logu;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;

/**
 * wjbili 统一取数层（第三轮）。
 *
 * <p>所有 B 站读请求默认以<b>手机客户端 android_hd 身份</b>发出：
 * {@link BiliAppSign#signExistingUrl} 给原 URL 追加 appkey 公共参数与 access_key 并重算
 * MD5 签名，配合 {@link NetWorkUtil#appHeaders()} 的 BiliDroid UA / app-key 头。
 * 接口路径与返回结构不变，现有 Model 可直接复用；这与 bilimiao2 的 REST 通道
 * （ApiHelper.createParams + MiaoHttp）是同一套身份体系。
 *
 * <p>严格模式（默认）：清掉 web WBI 签名与 {@code /wbi/} 路径段，只以 android_hd
 * 身份发出请求；即使返回错误也保持同一身份，绝不静默换回 web Cookie。
 * 排障时可关闭 {@code wjbili_app_api}，或打开 {@code wjbili_allow_web_fallback}。
 *
 * <p>注意：gRPC PlayView（app.bilibili.com 的 protobuf 专有接口）未接入，
 * 播放走 {@code fnval=1} 的 appkey REST 直链。
 */
public final class BiliAppFallback {

    private static final String SWITCH_KEY = "wjbili_app_api";
    private static final String FALLBACK_KEY = "wjbili_allow_web_fallback";
    private static final String TAG = "wjbili-api";

    private BiliAppFallback() {
    }

    /** 等价于 {@link NetWorkUtil#getJson(String)}，但优先走手机端身份。 */
    public static JSONObject get(String url) throws IOException, JSONException {
        return getInternal(url, null);
    }

    /** 两参数版本：回落时保留调用方指定的 web 请求头。 */
    public static JSONObject get(String url, ArrayList<String> webHeaders)
            throws IOException, JSONException {
        return getInternal(url, webHeaders);
    }

    private static JSONObject getInternal(String url, ArrayList<String> webHeaders)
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
        String appUrl = normalizeUrl(url);
        Log.i(TAG, "bilimiao " + BiliAppSign.APP_KEY_NAME + "/" + BiliAppSign.APP_KEY
                + " build/" + BiliAppSign.BUILD + " -> " + pathOnly(appUrl));
        JSONObject app = BiliAppApi.webViaApp(appUrl);
        if (app == null) {
            throw new IOException("手机端接口返回空响应：" + pathOnly(url));
        }
        if (app.optInt("code", -1) != 0 || app.isNull("data")) {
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
        }
        return app;
    }

    /** 只有 B 站自有域名才套 appkey 签名；第三方代理/自有服务器保持原样。 */
    private static boolean isBiliApi(String url) {
        return url != null && url.contains("bilibili.com");
    }

    /** bilimiao 使用非 WBI 老路径：x/player/playurl、x/web-interface/index/top/feed/rcmd 等。 */
    private static String normalizeUrl(String url) {
        return url.replace("/wbi/", "/");
    }

    private static String pathOnly(String url) {
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) : url;
    }
}

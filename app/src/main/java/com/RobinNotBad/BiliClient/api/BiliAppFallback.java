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
 * <p>若返回 {@code code != 0}（风控 / -412 / 参数不被接受）或抛异常，自动回落到
 * 原版 web 链路，保证列表不会因风控变空。开关 {@code wjbili_app_api} 默认 true。
 *
 * <p>注意：gRPC PlayView（app.bilibili.com 的 protobuf 专有接口）未接入，
 * 播放走 {@code fnval=1} 的 appkey REST 直链。
 */
public final class BiliAppFallback {

    private static final String SWITCH_KEY = "wjbili_app_api";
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
        if (SharedPreferencesUtil.getBoolean(SWITCH_KEY, true) && isBiliApi(url)) {
            try {
                // 脱敏日志：只输出身份与路径，不输出 access_key / sign 等凭据。
                // 真机可用 adb logcat -s wjbili-api 验证确实走的是手机端通道。
                Log.i(TAG, "app-api " + BiliAppSign.APP_KEY_NAME + "/" + BiliAppSign.APP_KEY
                        + " build/" + BiliAppSign.BUILD + " -> " + pathOnly(url));
                JSONObject app = BiliAppApi.webViaApp(url);
                if (app != null && app.optInt("code", -1) == 0 && !app.isNull("data")) {
                    return app;
                }
                Logu.v(TAG, "手机端通道未返回有效数据，回落 web：" + pathOnly(url));
            } catch (Throwable t) {
                // 网络错误 / JSON 异常 / 风控一律回落，不把异常抛给 UI 线程
                Logu.v(TAG, "手机端通道异常，回落 web：" + t.getClass().getSimpleName());
            }
        }
        return webHeaders == null ? NetWorkUtil.getJson(url) : NetWorkUtil.getJson(url, webHeaders);
    }

    /** 自有服务器（api.biliterminal.cn）等不能套 B 站 appkey 签名。 */
    private static boolean isBiliApi(String url) {
        return url != null && (url.contains("bilibili.com")
                || url.contains("biliapi.net") || url.contains("biliapi.com"));
    }

    private static String pathOnly(String url) {
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) : url;
    }
}

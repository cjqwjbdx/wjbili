package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.Logu;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;

/**
 * 手机端身份 ↔ web 身份的双通道取数层（wjbili 第二轮）。
 *
 * <p>设计取舍：原版 32 个 {@code *Api} 类里有 12 个走 {@code ConfInfoApi.signWBI}，
 * 返回 JSON 结构按 web 端解析。要彻底换成 {@code app.bilibili.com/x/v2/*} 必须
 * 逐个抓包核对字段并重写 Model；在没有真机响应样本的前提下硬改，只会得到一个
 * 「能编译但打开就空列表」的 APK。
 *
 * <p>因此这里采用增量迁移：
 * <ol>
 *   <li>先用 {@link BiliAppSign#signExistingUrl} 给原 URL 追加 appkey 公共参数 +
 *       {@code access_key} 并重算 sign，配合 {@link NetWorkUtil#appHeaders()} 以
 *       <b>手机客户端身份</b>请求；接口路径与返回结构完全不变，现有 Model 可直接复用。</li>
 *   <li>若返回 {@code code != 0}（风控 / -412 / 参数不被接受）或抛异常，
 *       自动回落到原版 web 链路，保证功能不退化。</li>
 * </ol>
 *
 * <p>开关：{@code SharedPreferencesUtil} 的 {@code wjbili_app_api}（默认 true）。
 * 真机上若发现 app 通道全量被风控，把它置 false 即可整体退回 web，无需重新编译。
 */
public final class BiliAppFallback {

    private static final String SWITCH_KEY = "wjbili_app_api";
    private static final String TAG = "wjbili-api";

    private BiliAppFallback() {
    }

    /** 等价于 {@link NetWorkUtil#getJson(String)}，但优先走手机端身份。 */
    public static JSONObject get(String url) throws IOException, JSONException {
        if (SharedPreferencesUtil.getBoolean(SWITCH_KEY, true)) {
            try {
                JSONObject app = BiliAppApi.webViaApp(url);
                if (app != null && app.optInt("code", -1) == 0 && !app.isNull("data")) {
                    return app;
                }
                Logu.v(TAG, "手机端通道未返回有效数据，回落 web：" + url);
            } catch (Throwable t) {
                // 网络错误 / JSON 异常 / 风控一律回落，不把异常抛给 UI 线程
                Logu.v(TAG, "手机端通道异常，回落 web：" + t.getClass().getSimpleName());
            }
        }
        return NetWorkUtil.getJson(url);
    }

    /** 两参数版本：回落时保留调用方指定的 web 请求头。 */
    public static JSONObject get(String url, ArrayList<String> webHeaders)
            throws IOException, JSONException {
        if (SharedPreferencesUtil.getBoolean(SWITCH_KEY, true)) {
            try {
                JSONObject app = BiliAppApi.webViaApp(url);
                if (app != null && app.optInt("code", -1) == 0 && !app.isNull("data")) {
                    return app;
                }
                Logu.v(TAG, "手机端通道未返回有效数据，回落 web：" + url);
            } catch (Throwable t) {
                Logu.v(TAG, "手机端通道异常，回落 web：" + t.getClass().getSimpleName());
            }
        }
        return NetWorkUtil.getJson(url, webHeaders);
    }
}

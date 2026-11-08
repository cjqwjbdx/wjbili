package com.RobinNotBad.BiliClient.api;

import android.graphics.Bitmap;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.QRCodeUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

/**
 * 登录门面：二维码 / 密码 / 短信三种方式全部对齐 bilimiao2 的 {@code apis/AuthApi.kt}。
 *
 * <p>三种方式拿到的都是同一份 LoginInfo（token_info + cookie_info + sso），
 * 统一由 {@link BiliAuth#saveLoginInfo} 落盘，之后所有 REST 请求由
 * {@link BiliAppSign} 注入 access_key、由 {@link NetWorkUtil#appHeaders()} 注入 Cookie。
 *
 * <p>为了让原版 QRLoginFragment 改动最小，二维码轮询结果仍适配成
 * {@code {"code":0,"data":{"code":<web状态码>}}} 的形状。
 */
public class LoginApi {

    private static BiliAppApi.QrTicket ticket;

    /** 手表小方屏用 240px 二维码足够，比原版 320px 少约 44% 位图内存。 */
    public static Bitmap getLoginQR() throws JSONException, IOException {
        ticket = BiliAppApi.requestAuthCode();
        return QRCodeUtil.createQRCodeBitmap(ticket.qrUrl, 240, 240);
    }

    /**
     * @return 适配后的 JSON：{@code {"code":0,"data":{"code":<web状态码>, ...token}}}
     */
    public static JSONObject getLoginState() throws IOException, JSONException {
        if (ticket == null) {
            throw new IOException("二维码尚未申请");
        }
        JSONObject root = BiliAppApi.poll(ticket.authCode, ticket.localId);
        int tvCode = root.optInt("code", -1);

        int webCode;
        switch (tvCode) {
            case 0:
                webCode = 0;
                break;
            case 86039:
                webCode = 86101;   // 未扫码
                break;
            case 86090:
                webCode = 86090;   // 已扫，待确认
                break;
            case 86038:
                webCode = 86038;   // 已失效
                break;
            default:
                webCode = tvCode;  // 交给 UI 的 default 分支提示
                break;
        }

        JSONObject data = new JSONObject();
        data.put("code", webCode);
        if (tvCode == 0) {
            JSONObject token = root.optJSONObject("data");
            if (token == null || !BiliAuth.saveLoginInfo(token)) {
                throw new IOException("登录成功但未返回有效 token/cookie");
            }
            // 保留 token 字段兼容旧 UI（真正落盘已由 BiliAuth 完成）
            data.put("access_token", token.optString("access_token", ""));
            data.put("refresh_token", token.optString("refresh_token", ""));
            data.put("mid", token.optLong("mid", 0));
        }

        JSONObject adapted = new JSONObject();
        adapted.put("code", 0);
        adapted.put("data", data);
        return adapted;
    }

    /** 账号密码登录（bilimiao LoginPage）。@return {@code {ok, msg}} */
    public static JSONObject loginByPassword(String username, String password) throws Exception {
        return normalize(BiliAppApi.passwordLogin(username, password), "密码登录");
    }

    /** 发送短信验证码（bilimiao SMSLoginPage）。@return {@code {ok, msg, captcha_key}} */
    public static JSONObject sendSmsCode(String cid, String tel) throws Exception {
        JSONObject root = BiliAppApi.smsLoginSend(cid, tel);
        JSONObject out = new JSONObject();
        int code = root.optInt("code", -1);
        if (code != 0) {
            out.put("ok", false);
            out.put("msg", root.optString("message", "验证码发送失败 code=" + code));
            return out;
        }
        JSONObject data = root.optJSONObject("data");
        String captchaKey = data == null ? "" : data.optString("captcha_key", "");
        out.put("ok", true);
        out.put("msg", "验证码已发送");
        out.put("captcha_key", captchaKey);
        if (data != null && !data.isNull("recaptcha_url")) {
            out.put("msg", "需要人机验证，建议改用二维码登录");
        }
        return out;
    }

    /** 短信验证码登录（bilimiao SMSLoginPage）。@return {@code {ok, msg}} */
    public static JSONObject loginBySms(String cid, String tel, String code, String captchaKey)
            throws Exception {
        return normalize(BiliAppApi.smsLogin(cid, tel, code, captchaKey), "短信登录");
    }

    private static JSONObject normalize(JSONObject root, String tag) throws JSONException {
        JSONObject out = new JSONObject();
        int code = root.optInt("code", -1);
        if (code != 0) {
            out.put("ok", false);
            out.put("msg", root.optString("message", tag + "失败 code=" + code));
            return out;
        }
        JSONObject data = root.optJSONObject("data");
        if (data == null) {
            out.put("ok", false);
            out.put("msg", tag + "未返回数据");
            return out;
        }
        if (BiliAuth.saveLoginInfo(data)) {
            out.put("ok", true);
            out.put("msg", "登录成功");
            return out;
        }
        if (data.optString("url", "").contains("tmp_token")) {
            out.put("ok", false);
            out.put("msg", "账号需要二次验证，请改用二维码登录");
        } else {
            out.put("ok", false);
            out.put("msg", tag + "未返回 token，请改用二维码登录");
        }
        return out;
    }

    /**
     * bilimiao 的 {@code AuthApi.sso()} 是定义了但没有任何调用者的遗留接口，
     * 这里保留同名方法以免改动调用点；登录所需的跨域 Cookie 已由
     * {@code BiliAuth.saveLoginInfo()} 从 cookie_info 直接写入。
     */
    public static void requestSSOs() {
        NetWorkUtil.refreshHeaders();
    }
}

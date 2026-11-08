package com.RobinNotBad.BiliClient.api;

import android.graphics.Bitmap;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.QRCodeUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

/**
 * 扫码登录 —— 已从「Web 扫码 + Cookie + SSO 跨域写 Cookie」切换到
 * 「TV 扫码 + access_key」手机客户端身份。
 *
 * <p>原版代码修改自腕上哔哩的开源项目；本轮 TV 流程移植自 bilimiao2
 * {@code apis/AuthApi.kt}（GPL-3.0）。
 *
 * <p>为了让 QRLoginFragment 的改动最小，这里把 TV poll 的状态码适配成
 * 原 Web poll 的形状（{@code data.code}），并在成功时附带 token 字段。
 */
public class LoginApi {

    private static BiliAppApi.QrTicket ticket;

    /** 手表小方屏用 240px 二维码足够，比原版 320px 少约 44% 位图内存。 */
    public static Bitmap getLoginQR() throws JSONException, IOException {
        ticket = BiliAppApi.requestAuthCode(null);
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
            if (token == null) {
                throw new IOException("登录成功但未返回 token");
            }
            data.put("access_token", token.optString("access_token", ""));
            data.put("refresh_token", token.optString("refresh_token", ""));
            data.put("mid", token.optLong("mid", 0));
            data.put("expires_in", token.optLong("expires_in", 0));
        }

        JSONObject adapted = new JSONObject();
        adapted.put("code", 0);
        adapted.put("data", data);
        return adapted;
    }

    /**
     * 手机端 access_key 体系没有 SSO 跨域写 Cookie 流程，保留方法名以免改动调用点。
     */
    public static void requestSSOs() {
        NetWorkUtil.refreshHeaders();
    }
}

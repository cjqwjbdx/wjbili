package com.RobinNotBad.BiliClient.api;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * B 站手机客户端（android_hd）appkey 签名层。
 *
 * <p>移植自 bilimiao2 的 {@code bilimiao-comm/.../network/ApiHelper.kt}（GPL-3.0），
 * 对齐其 {@code createParams()} 与 {@code getSing(Map, secret)}：
 * 静态 appkey/appsec + 公共参数 + 对 "k=URLEncode(v)" 字符串排序拼接 + MD5。
 *
 * <p>本类刻意保持纯 Java、零 Android 依赖，便于用 javac 单独编译验证；
 * 登录凭据由宿主通过 {@link TokenStore} 注入。
 *
 * <p><b>重要：</b>登录与后续请求必须使用同一套 appkey。全工程只用 HD 这一对，
 * 不要与 {@code 1d8b6e7d45233436}（普通安卓版）混用——APP 版 appkey 无法走 TV 扫码登录。
 */
public final class BiliAppSign {

    public static final String APP_KEY = "dfca71928277209b";
    private static final String APP_SECRET = "b5475a8825547a4fc26c7d518eaaa02e";

    public static final String APP_KEY_NAME = "android_hd";
    public static final String MOBI_APP = "android_hd";
    public static final String BUILD = "1450000";
    public static final String VERSION = "1.45.0";
    public static final String STATISTICS =
            "{\"appId\":5,\"platform\":3,\"version\":\"1.45.0\",\"abtest\":\"\"}";
    public static final String USER_AGENT =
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

    /** 令牌来源由宿主注入，避免本类依赖 Android Context。 */
    public interface TokenStore {
        String accessKey();
        String mid();
    }

    private static volatile TokenStore tokenStore;

    public static void setTokenStore(TokenStore store) {
        tokenStore = store;
    }

    private BiliAppSign() {
    }

    /**
     * 生成含公共参数与 sign 的完整参数表（值仍为原文，拼 URL/form 时再编码）。
     * 与 ApiHelper.createParams 一致：未登录不注入 access_key/mid。
     */
    public static Map<String, String> buildParams(Map<String, String> extra) {
        LinkedHashMap<String, String> p = new LinkedHashMap<>();
        p.put("appkey", APP_KEY);
        p.put("platform", "android");
        p.put("channel", "bili");
        p.put("mobi_app", MOBI_APP);
        p.put("statistics", STATISTICS);
        p.put("build", BUILD);
        p.put("c_locale", "zh_CN");
        p.put("s_locale", "zh_CN");
        p.put("ts", Long.toString(System.currentTimeMillis() / 1000L));
        if (extra != null) {
            p.putAll(extra);
        }
        TokenStore store = tokenStore;
        if (store != null) {
            // 对齐 ApiHelper.createParams：未登录不注入 access_key/mid。
            // 旧版本升级后可能残留 access_key 但 mid=0，这种半损坏登录态会被风控，
            // 表现为 playurl 等敏感接口返回 HTML 验证页而不是 JSON。
            String mid = store.mid();
            boolean loggedIn = mid != null && !mid.isEmpty() && !"0".equals(mid);
            if (loggedIn) {
                String ak = store.accessKey();
                if (ak != null && !ak.isEmpty()) p.put("access_key", ak);
                if (!p.containsKey("mid")) p.put("mid", mid);
            }
        }
        p.put("sign", sign(p));
        return p;
    }

    /**
     * 与 ApiHelper.getSing(Map, secret) 完全一致：
     * 先把每个非空参数变成 "k=URLEncode(v)"，对这些字符串做字典序排序，
     * 用 & 连接后追加密钥取 MD5（小写、补零）。
     */
    public static String sign(Map<String, String> params) {
        List<String> pairs = new ArrayList<>();
        for (Map.Entry<String, String> e : params.entrySet()) {
            String k = e.getKey();
            String v = e.getValue();
            if (k == null || k.isEmpty() || v == null || v.isEmpty() || "sign".equals(k)) {
                continue;
            }
            pairs.add(k + "=" + enc(v));
        }
        Collections.sort(pairs);
        StringBuilder raw = new StringBuilder();
        for (String pair : pairs) {
            if (raw.length() > 0) {
                raw.append('&');
            }
            raw.append(pair);
        }
        return md5(raw.toString() + APP_SECRET);
    }

    /** 构造可直接 GET 的完整 URL。 */
    public static String url(String base, Map<String, String> extra) {
        StringBuilder sb = new StringBuilder(base);
        sb.append(base.indexOf('?') >= 0 ? '&' : '?');
        appendEncoded(sb, buildParams(extra));
        return sb.toString();
    }

    /**
     * 给一个「已经拼好的」URL 追加手机客户端公共参数并重算签名。
     *
     * <p>用于增量迁移：原版那些走 web WBI 的接口（如 {@code wbi/search/type}）路径不变、
     * 返回 JSON 结构也不变，只是额外带上 appkey 身份与 access_key 后以手机客户端身份发起。
     * 已编码的 query 会先解码，避免 {@link #url(String, Map)} 二次编码导致签名不匹配。
     */
    public static String signExistingUrl(String fullUrl) {
        int q = fullUrl.indexOf('?');
        String base = q >= 0 ? fullUrl.substring(0, q) : fullUrl;
        LinkedHashMap<String, String> extra = new LinkedHashMap<>();
        if (q >= 0 && q + 1 < fullUrl.length()) {
            for (String pair : fullUrl.substring(q + 1).split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                String k = eq >= 0 ? pair.substring(0, eq) : pair;
                String v = eq >= 0 ? pair.substring(eq + 1) : "";
                // WBI 是 web 身份的产物，bilimiao 的请求里不存在，必须剔除，
                // 否则服务端可能按 web 规则校验 w_rid 而拒绝 appkey 签名。
                if ("w_rid".equals(k) || "wts".equals(k) || "wbi".equals(k)
                        || k.startsWith("dm_img") || "web_location".equals(k)) {
                    continue;
                }
                try {
                    extra.put(URLDecoder.decode(k, "UTF-8"), URLDecoder.decode(v, "UTF-8"));
                } catch (Exception e) {
                    extra.put(k, v);
                }
            }
        }
        return url(base, extra);
    }

    /** 构造 application/x-www-form-urlencoded 请求体（POST 用，同样带签名）。 */
    public static String form(Map<String, String> extra) {
        StringBuilder sb = new StringBuilder();
        appendEncoded(sb, buildParams(extra));
        return sb.toString();
    }

    private static void appendEncoded(StringBuilder sb, Map<String, String> params) {
        boolean first = true;
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (!first) {
                sb.append('&');
            }
            first = false;
            sb.append(e.getKey()).append('=').append(enc(e.getValue()));
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 not supported", e);
        }
    }

    private static String md5(String s) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(s.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                int v = b & 0xff;
                if (v < 0x10) {
                    hex.append('0');
                }
                hex.append(Integer.toHexString(v));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException e) {
            throw new IllegalStateException("MD5/UTF-8 not supported", e);
        }
    }
}

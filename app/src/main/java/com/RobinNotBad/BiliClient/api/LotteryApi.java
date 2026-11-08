package com.RobinNotBad.BiliClient.api;

import com.RobinNotBad.BiliClient.util.NetWorkUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动态抽奖信息（只读）。
 *
 * <p>接口：{@code https://api.vc.bilibili.com/lottery_svr/v1/lottery_svr/lottery_notice}
 * 参数 {@code business_id=<动态id>&bussiness_type=1}（1 = 动态抽奖），
 * csrf 为非必填，因此匿名也能查开奖时间与参与人数。
 *
 * <p><b>刻意不做</b>自动转发 / 自动关注 / 自动参与：那属于写操作，
 * 既有账号风控风险，也与 512 MB 低内存目标无关。本类只提供一个轻量查询，
 * UI 入口可挂在动态详情页。
 *
 * <p>接口参数依据 bilibili-API-collect「获取动态详情 / 抽奖信息」文档。
 */
public final class LotteryApi {

    private static final String NOTICE_URL =
            "https://api.vc.bilibili.com/lottery_svr/v1/lottery_svr/lottery_notice";

    private LotteryApi() {
    }

    public static final class LotteryInfo {
        public long lotteryId;
        public long senderUid;
        /** 0 = 未开奖，2 = 已开奖 */
        public int status;
        /** 开奖时间，UNIX 秒 */
        public long lotteryTime;
        public int participants;
        public int firstPrize;
        public int secondPrize;
        public int thirdPrize;
        public boolean participated;
        public boolean reposted;
        public boolean followed;
        public String detailUrl;

        public boolean isFinished() {
            return status == 2;
        }
    }

    /** 查询某条动态绑定的抽奖信息；不是抽奖动态时返回 null。 */
    public static LotteryInfo getNotice(String dynamicId) throws IOException, JSONException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("business_id", dynamicId);
        p.put("bussiness_type", "1");

        StringBuilder url = new StringBuilder(NOTICE_URL).append('?');
        boolean first = true;
        for (Map.Entry<String, String> e : p.entrySet()) {
            if (!first) {
                url.append('&');
            }
            first = false;
            url.append(e.getKey()).append('=').append(e.getValue());
        }

        // 该接口属 web/vc 体系，沿用现有 webHeaders；csrf 非必填，不传。
        ArrayList<String> headers = NetWorkUtil.webHeaders;
        JSONObject root = BiliAppFallback.get(url.toString(), headers);
        if (root.optInt("code", -1) != 0) {
            return null;
        }
        JSONObject d = root.optJSONObject("data");
        if (d == null || !d.has("lottery_id")) {
            return null;
        }

        LotteryInfo info = new LotteryInfo();
        info.lotteryId = d.optLong("lottery_id", 0);
        info.senderUid = d.optLong("sender_uid", 0);
        info.status = d.optInt("status", 0);
        info.lotteryTime = d.optLong("lottery_time", 0);
        info.participants = d.optInt("participants", 0);
        info.firstPrize = d.optInt("first_prize", 0);
        info.secondPrize = d.optInt("second_prize", 0);
        info.thirdPrize = d.optInt("third_prize", 0);
        info.participated = d.optBoolean("participated", false);
        info.reposted = d.optBoolean("reposted", false);
        info.followed = d.optBoolean("followed", false);
        info.detailUrl = d.optString("lottery_detail_url", "");
        return info;
    }
}

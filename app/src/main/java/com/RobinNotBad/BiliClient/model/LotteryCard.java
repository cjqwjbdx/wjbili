package com.RobinNotBad.BiliClient.model;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 抽奖动态卡片（wjbili 0.4.0）。
 *
 * <p>一条「抽奖动态」就是动态流里的一条普通动态，只是被识别为抽奖并额外解析了
 * 奖品 / 开奖时间 / 状态。字段全部来自 {@code x/polymer/web-dynamic/v1/feed/all}
 * 的 {@code modules}，不依赖已废弃的 {@code lottery_notice} 接口。
 */
public final class LotteryCard {

    /** 动态 ID（id_str），用于拼 {@code https://t.bilibili.com/<id>}。 */
    public String dynamicId;
    public String ownerName;
    public String ownerFace;
    public long ownerMid;
    public String pubTime;
    public long pubTs;

    /** 动态正文（含转发原文），已压掉多余空白。 */
    public String content;
    /** 首张配图或视频封面，可能为空。 */
    public String cover;

    public long forwardCount;
    public long commentCount;
    public long likeCount;

    /** 0=进行中，2=已开奖，见 LotteryApi.STATUS_*。 */
    public int status;
    /** 从正文解析出的奖品描述，可能为空。 */
    public String prize;
    /** 从正文解析出的开奖时间描述，可能为空。 */
    public String openTime;
    /** 是否命中 B 站官方「互动抽奖」附加卡片。 */
    public boolean official;
    /** 用户手动加入 / 收藏，来自本地，不参与分页刷新。 */
    public boolean local;

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", dynamicId);
        o.put("name", ownerName);
        o.put("face", ownerFace);
        o.put("mid", ownerMid);
        o.put("time", pubTime);
        o.put("ts", pubTs);
        o.put("text", content);
        o.put("cover", cover);
        o.put("forward", forwardCount);
        o.put("comment", commentCount);
        o.put("like", likeCount);
        o.put("status", status);
        o.put("prize", prize);
        o.put("open", openTime);
        o.put("official", official);
        return o;
    }

    public static LotteryCard fromJson(JSONObject o) {
        LotteryCard c = new LotteryCard();
        c.dynamicId = o.optString("id", "");
        c.ownerName = o.optString("name", "");
        c.ownerFace = o.optString("face", "");
        c.ownerMid = o.optLong("mid", 0);
        c.pubTime = o.optString("time", "");
        c.pubTs = o.optLong("ts", 0);
        c.content = o.optString("text", "");
        c.cover = o.optString("cover", "");
        c.forwardCount = o.optLong("forward", 0);
        c.commentCount = o.optLong("comment", 0);
        c.likeCount = o.optLong("like", 0);
        c.status = o.optInt("status", 0);
        c.prize = o.optString("prize", "");
        c.openTime = o.optString("open", "");
        c.official = o.optBoolean("official", false);
        c.local = true;
        return c;
    }
}

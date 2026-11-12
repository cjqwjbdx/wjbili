package com.RobinNotBad.BiliClient.api;

import android.text.TextUtils;
import android.util.Log;

import com.RobinNotBad.BiliClient.model.LotteryCard;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 抽奖动态流（wjbili 0.4.0）。
 *
 * <p><b>为什么不再用 lottery_notice</b>：0.2/0.3 的抽奖页是「输入动态 ID → 查一段文本」，
 * 而 {@code api.vc.bilibili.com/lottery_svr/v1/lottery_svr/lottery_notice} 在 2026 年
 * 对真实动态 ID 也稳定返回 {@code code=-9999 服务系统错误}，接口已废弃。
 *
 * <p><b>现在的数据源</b>：{@code x/polymer/web-dynamic/v1/feed/all}（B 站动态流）。
 * 带 android_hd appkey 签名与 access_key 实测返回 {@code code=0}、约 20 条/页，
 * 含 {@code has_more} / {@code offset} 游标分页。从流里识别抽奖动态，解析成
 * {@link LotteryCard}，一屏屏卡片展示——这才是「像刷动态」的形态。
 *
 * <p>抽奖动态在关注流里密度不高（实测 4 页 81 条约 2 条），因此一次刷新会连续扫描
 * 多页（{@link #loadPage}），并把命中过的卡片写入本地缓存累积，避免列表空白。
 * 单条解析失败一律跳过，绝不把 JSONException 冒泡到全局线程池（0.3.1 卡死事故的教训）。
 *
 * <p>只读：不自动转发、关注或参与。详情里提供打开原动态链接的入口。
 */
public final class LotteryApi {

    private static final String TAG = "wjbili-lottery";
    private static final String FEED_ALL =
            "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?type=all&timezone_offset=-480";
    private static final String NOTICE_URL =
            "https://api.vc.bilibili.com/lottery_svr/v1/lottery_svr/lottery_notice";

    /** 卡片缓存（本地累积，离线也能刷）。 */
    private static final String CACHE_KEY = "wjbili_lottery_cache";
    /** 用户手动加入的动态 ID。 */
    private static final String MANUAL_KEY = "wjbili_lottery_manual";
    private static final int CACHE_LIMIT = 60;

    public static final int STATUS_RUNNING = 0;
    public static final int STATUS_FINISHED = 2;

    /** 明确抽奖语义的关键词。 */
    private static final String[] LOTTERY_WORDS = {
            "互动抽奖", "转发抽奖", "抽奖", "开奖", "中奖", "抽送", "转发抽",
            "锦鲤", "抽中", "抽位", "随机抽", "评论区抽", "抽奖详情", "奖品"
    };
    private static final Pattern PRIZE_BRACKET = Pattern.compile("【([^】]{1,40})】");
    private static final Pattern PRIZE_COUNT = Pattern.compile("抽\\s*(\\d+)\\s*(?:位|人|名|个)");
    private static final Pattern OPEN_DATE = Pattern.compile("(\\d{1,2}\\s*月\\s*\\d{1,2}\\s*[日号])");
    private static final Pattern OPEN_RELATIVE = Pattern.compile("(\\d+)\\s*(?:天|小时)[后内]\\s*(?:开奖|抽)");
    private static final Pattern OPEN_LABEL = Pattern.compile("开奖时间[:：]?\\s*([^，。;；\\n]{2,24})");
    private static final String[] FINISHED_WORDS = {
            "恭喜", "中奖名单", "已开奖", "开奖结果", "获奖", "已私信", "获得【", "抽中名单"
    };

    private LotteryApi() {
    }

    public static final class Page {
        public final List<LotteryCard> cards;
        public final String nextOffset;
        public final boolean hasMore;
        public final int scanned;

        Page(List<LotteryCard> cards, String nextOffset, boolean hasMore, int scanned) {
            this.cards = cards;
            this.nextOffset = nextOffset;
            this.hasMore = hasMore;
            this.scanned = scanned;
        }
    }

    /**
     * 连续扫描若干页动态流，收集抽奖动态。
     *
     * @param startOffset 起始游标，首次传空串
     * @param pageBudget  最多扫几页（512MB 设备建议 3~5）
     */
    public static Page loadPage(String startOffset, int pageBudget) throws IOException, JSONException {
        List<LotteryCard> hits = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        String offset = startOffset == null ? "" : startOffset;
        boolean hasMore = true;
        int scanned = 0;

        for (int p = 0; p < pageBudget && hasMore; p++) {
            StringBuilder url = new StringBuilder(FEED_ALL);
            // 显式带 access_key：feed/all 按 B 站动态流规则校验登录态，
            // 而 0.3.1 起 BiliAppSign 在 mid=0 的半损坏登录态下不注入 token，
            // 这里单独补上，保证抽奖流可用且不改动其他接口的行为。
            String ak = SharedPreferencesUtil.getString(SharedPreferencesUtil.access_key, "");
            if (!TextUtils.isEmpty(ak)) url.append("&access_key=").append(ak);
            if (!TextUtils.isEmpty(offset)) url.append("&offset=").append(offset);

            JSONObject root = BiliAppFallback.get(url.toString());
            int code = root.optInt("code", -1);
            if (code != 0) {
                if (code == -101 || code == 4100000) {
                    throw new IOException("需要登录 B 站账号才能刷抽奖动态");
                }
                throw new IOException("动态流返回 code=" + code + " " + root.optString("message"));
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) break;
            JSONArray items = data.optJSONArray("items");
            if (items == null) break;

            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                try {
                    LotteryCard card = parseCard(item);
                    if (card != null && !TextUtils.isEmpty(card.dynamicId)
                            && seen.add(card.dynamicId)) {
                        hits.add(card);
                    }
                } catch (Throwable ignored) {
                    // 单条动态结构异常不该拖垮整页
                }
            }
            scanned += items.length();
            hasMore = data.optBoolean("has_more", false);
            offset = data.optString("offset", "");
            if (TextUtils.isEmpty(offset)) hasMore = false;
        }

        Collections.sort(hits, new Comparator<LotteryCard>() {
            @Override
            public int compare(LotteryCard a, LotteryCard b) {
                return Long.compare(b.pubTs, a.pubTs);
            }
        });
        Log.i(TAG, "feed scanned=" + scanned + " lottery=" + hits.size() + " next=" + offset);
        return new Page(hits, offset, hasMore, scanned);
    }

    /** 把动态流的一条 item 解析成抽奖卡片；非抽奖动态返回 null。 */
    private static LotteryCard parseCard(JSONObject item) throws JSONException {
        JSONObject modules = item.optJSONObject("modules");
        if (modules == null) return null;
        JSONObject author = modules.optJSONObject("module_author");
        JSONObject dynamic = modules.optJSONObject("module_dynamic");
        if (author == null || dynamic == null) return null;

        // 正文：本条 desc + 被转发动态的 desc（抽奖条件常写在原文里）
        StringBuilder text = new StringBuilder();
        JSONObject desc = dynamic.optJSONObject("desc");
        if (desc != null) appendText(text, desc.optString("text", ""));
        JSONObject topic = dynamic.optJSONObject("topic");
        if (topic != null) appendText(text, topic.optString("name", ""));
        JSONObject orig = item.optJSONObject("orig");
        if (orig != null) {
            JSONObject om = orig.optJSONObject("modules");
            if (om != null) {
                JSONObject od = om.optJSONObject("module_dynamic");
                if (od != null) {
                    JSONObject odd = od.optJSONObject("desc");
                    if (odd != null) appendText(text, odd.optString("text", ""));
                }
            }
        }
        String content = text.toString().trim();

        // 官方「互动抽奖」附加卡片：module_dynamic.additional / module_additional
        boolean official = hasOfficialLottery(modules, dynamic);
        if (!official && !isLotteryText(content)) return null;

        LotteryCard c = new LotteryCard();
        c.dynamicId = item.optString("id_str", "");
        c.ownerName = author.optString("name", "");
        c.ownerFace = author.optString("face", "");
        c.ownerMid = author.optLong("mid", 0);
        c.pubTime = author.optString("pub_time", "");
        c.pubTs = author.optLong("pub_ts", 0);
        c.content = content;
        c.cover = firstCover(dynamic, orig);
        JSONObject stat = modules.optJSONObject("module_stat");
        if (stat != null) {
            c.forwardCount = countOf(stat, "forward");
            c.commentCount = countOf(stat, "comment");
            c.likeCount = countOf(stat, "like");
        }
        c.official = official;
        c.prize = parsePrize(content);
        c.openTime = parseOpenTime(content);
        c.status = isFinished(content) ? STATUS_FINISHED : STATUS_RUNNING;
        return c;
    }

    private static void appendText(StringBuilder sb, String s) {
        if (s == null || s.trim().isEmpty()) return;
        String t = s.replaceAll("\\s+", " ").trim();
        if (sb.length() > 0) sb.append("  ›  ");
        sb.append(t);
    }

    private static boolean hasOfficialLottery(JSONObject modules, JSONObject dynamic) {
        JSONObject a = dynamic.optJSONObject("additional");
        JSONObject b = modules.optJSONObject("module_additional");
        String blob = (a == null ? "" : a.toString()) + (b == null ? "" : b.toString());
        return blob.contains("ADDITIONAL_TYPE_LOTTERY") || blob.contains("\"lottery\"");
    }

    private static boolean isLotteryText(String s) {
        if (TextUtils.isEmpty(s)) return false;
        for (String w : LOTTERY_WORDS) if (s.contains(w)) return true;
        Matcher m = PRIZE_COUNT.matcher(s);
        return m.find() && (s.contains("送") || s.contains("关注") || s.contains("转发"));
    }

    private static long countOf(JSONObject stat, String key) {
        JSONObject o = stat.optJSONObject(key);
        return o == null ? 0 : o.optLong("count", 0);
    }

    private static String firstCover(JSONObject dynamic, JSONObject orig) {
        String s = coverFromMajor(dynamic.optJSONObject("major"));
        if (!TextUtils.isEmpty(s)) return s;
        JSONObject add = dynamic.optJSONObject("additional");
        if (add != null) {
            JSONObject goods = add.optJSONObject("goods");
            if (goods != null) {
                JSONArray gi = goods.optJSONArray("items");
                if (gi != null && gi.length() > 0) {
                    JSONObject g = gi.optJSONObject(0);
                    if (g != null) {
                        String cover = g.optString("cover", "");
                        if (!TextUtils.isEmpty(cover)) return cover;
                    }
                }
            }
        }
        if (orig != null) {
            JSONObject om = orig.optJSONObject("modules");
            if (om != null) {
                JSONObject od = om.optJSONObject("module_dynamic");
                if (od != null) return coverFromMajor(od.optJSONObject("major"));
            }
        }
        return "";
    }

    private static String coverFromMajor(JSONObject major) {
        if (major == null) return "";
        String[] keys = {"archive", "draw", "opus", "article", "pgc", "live_rcmd", "common"};
        for (String k : keys) {
            JSONObject body = major.optJSONObject(k);
            if (body == null) continue;
            String cover = body.optString("cover", "");
            if (!TextUtils.isEmpty(cover)) return cover;
            JSONArray arr = body.optJSONArray("items");
            if (arr == null) arr = body.optJSONArray("pics");
            if (arr != null && arr.length() > 0) {
                JSONObject first = arr.optJSONObject(0);
                if (first != null) {
                    String src = first.optString("src", "");
                    if (TextUtils.isEmpty(src)) src = first.optString("url", "");
                    if (!TextUtils.isEmpty(src)) return src;
                }
            }
        }
        return "";
    }

    private static String parsePrize(String s) {
        if (TextUtils.isEmpty(s)) return "";
        Matcher m = PRIZE_BRACKET.matcher(s);
        if (m.find()) return "【" + m.group(1) + "】";
        m = PRIZE_COUNT.matcher(s);
        if (m.find()) {
            int end = Math.min(s.length(), m.end() + 24);
            return s.substring(m.start(), end).replaceAll("\\s+", " ").trim();
        }
        return "";
    }

    private static String parseOpenTime(String s) {
        if (TextUtils.isEmpty(s)) return "";
        Matcher m = OPEN_LABEL.matcher(s);
        if (m.find()) return m.group(1).trim();
        m = OPEN_DATE.matcher(s);
        if (m.find()) return m.group(1).replaceAll("\\s+", "") + "开奖";
        m = OPEN_RELATIVE.matcher(s);
        if (m.find()) return m.group().replaceAll("\\s+", "");
        return "";
    }

    private static boolean isFinished(String s) {
        if (TextUtils.isEmpty(s)) return false;
        for (String w : FINISHED_WORDS) if (s.contains(w)) return true;
        return false;
    }

    // ---------------------------------------------------------------- 本地缓存 / 手动加入

    /** 读取本地累积的抽奖卡片（按时间倒序）。 */
    public static List<LotteryCard> loadCache() {
        List<LotteryCard> list = new ArrayList<>();
        String raw = SharedPreferencesUtil.getString(CACHE_KEY, "");
        if (TextUtils.isEmpty(raw)) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                LotteryCard c = LotteryCard.fromJson(o);
                if (c != null && !TextUtils.isEmpty(c.dynamicId)) list.add(c);
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    /** 合并新抓到的卡片并落盘；返回合并后的完整列表。 */
    public static List<LotteryCard> mergeCache(List<LotteryCard> incoming) {
        List<LotteryCard> all = loadCache();
        Set<String> ids = new LinkedHashSet<>();
        for (LotteryCard c : all) ids.add(c.dynamicId);
        for (LotteryCard c : incoming) {
            if (c != null && !TextUtils.isEmpty(c.dynamicId) && ids.add(c.dynamicId)) {
                all.add(c);
            }
        }
        Collections.sort(all, new Comparator<LotteryCard>() {
            @Override
            public int compare(LotteryCard a, LotteryCard b) {
                return Long.compare(b.pubTs, a.pubTs);
            }
        });
        if (all.size() > CACHE_LIMIT) all = new ArrayList<>(all.subList(0, CACHE_LIMIT));
        saveCache(all);
        return all;
    }

    private static void saveCache(List<LotteryCard> list) {
        JSONArray arr = new JSONArray();
        for (LotteryCard c : list) {
            try {
                arr.put(c.toJson());
            } catch (Throwable ignored) {
            }
        }
        SharedPreferencesUtil.putString(CACHE_KEY, arr.toString());
    }

    /** 用户手动加入一条动态（粘贴链接或纯数字 ID）。 */
    public static LotteryCard addManual(String input) {
        String id = extractDynamicId(input);
        if (TextUtils.isEmpty(id)) return null;
        for (LotteryCard c : loadCache()) if (id.equals(c.dynamicId)) return c;
        LotteryCard c = new LotteryCard();
        c.dynamicId = id;
        c.ownerName = "手动加入的抽奖";
        c.pubTime = "本地";
        c.pubTs = System.currentTimeMillis() / 1000L;
        c.content = "点击卡片打开原动态查看奖品与参与方式（动态 ID " + id + "）";
        c.status = STATUS_RUNNING;
        c.local = true;
        mergeCache(Collections.singletonList(c));
        Set<String> manual = new LinkedHashSet<>(loadManual());
        manual.add(id);
        SharedPreferencesUtil.putString(MANUAL_KEY, new JSONArray(manual).toString());
        return c;
    }

    public static List<String> loadManual() {
        List<String> out = new ArrayList<>();
        String raw = SharedPreferencesUtil.getString(MANUAL_KEY, "");
        if (TextUtils.isEmpty(raw)) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i, ""));
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void removeManual(String id) {
        List<LotteryCard> all = loadCache();
        List<LotteryCard> kept = new ArrayList<>();
        for (LotteryCard c : all) if (!id.equals(c.dynamicId)) kept.add(c);
        saveCache(kept);
        Set<String> manual = new LinkedHashSet<>(loadManual());
        manual.remove(id);
        SharedPreferencesUtil.putString(MANUAL_KEY, new JSONArray(manual).toString());
    }

    public static String extractDynamicId(String input) {
        if (TextUtils.isEmpty(input)) return "";
        String s = input.trim();
        Matcher m = Pattern.compile("(\\d{15,25})").matcher(s);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(\\d{6,14})").matcher(s);
        if (m.find()) return m.group(1);
        return "";
    }

    /** 详情页的可选查询：老接口已废弃，失败时返回 null 且不影响页面。 */
    public static JSONObject getNotice(String dynamicId) {
        try {
            String url = NOTICE_URL + "?business_id=" + dynamicId + "&bussiness_type=1";
            JSONObject root = BiliAppFallback.get(url);
            if (root.optInt("code", -1) == 0 && root.optJSONObject("data") != null) return root;
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String dynamicUrl(String id) {
        return "https://t.bilibili.com/" + id;
    }
}

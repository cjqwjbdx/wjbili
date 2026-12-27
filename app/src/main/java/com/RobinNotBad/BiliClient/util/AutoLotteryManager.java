package com.RobinNotBad.BiliClient.util;

import android.text.TextUtils;
import android.util.Log;

import com.RobinNotBad.BiliClient.api.AutoLotteryApi;
import com.RobinNotBad.BiliClient.api.LotteryApi;
import com.RobinNotBad.BiliClient.model.LotteryCard;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * wjbili 0.6.0：自动抽奖引擎（取代 0.4.0/0.5.0 的抽奖动态流界面）。
 *
 * <p>用户选择的是「自动按要求就可以了」：不再提供抽奖页面，应用启动后后台扫一遍关注流，
 * 遇到进行中的抽奖动态，解析正文里要求做的动作（关注 / 点赞 / 转发 / 评论）并自动完成。
 *
 * <p>风控与安全阀：
 * <ul>
 *   <li>仅登录后执行（mid + access_key 都在才跑）；</li>
 *   <li>2 小时最多扫一次（{@link #PREF_LAST_RUN}），每次最多扫 3 页动态流（约 60 条）；</li>
 *   <li>每条动态只参与一次（{@link #PREF_DONE} 持久化去重），参与记录保留最近 300 条；</li>
 *   <li>每天最多参与 {@value #DAILY_LIMIT} 条，动作之间间隔 {@value #ACTION_DELAY_MS} ms；</li>
 *   <li>设置 → 实验室 有开关 {@link #PREF_ENABLE} 与评论内容 {@link #PREF_COMMENT}，关掉即完全停用。</li>
 * </ul>
 * 识别不出任何动作（比如纯口令抽奖）的动态会被记为「跳过」，不会乱发评论。
 */
public final class AutoLotteryManager {

    private static final String TAG = "wjbili-autolottery";

    /** 开关（默认开） */
    public static final String PREF_ENABLE = "wjbili_auto_lottery";
    /** 正文要求评论时自动发送的内容 */
    public static final String PREF_COMMENT = "wjbili_auto_lottery_comment";
    /** 已参与/已跳过的动态记录：{dynamicId: "时间戳|结果"} */
    private static final String PREF_DONE = "wjbili_auto_lottery_done";
    private static final String PREF_LAST_RUN = "wjbili_auto_lottery_last_run";
    private static final String PREF_DAY = "wjbili_auto_lottery_day";
    private static final String PREF_DAY_COUNT = "wjbili_auto_lottery_day_count";

    private static final long RUN_INTERVAL_MS = 2 * 60 * 60 * 1000L;
    private static final int SCAN_PAGES = 3;
    private static final int DAILY_LIMIT = 20;
    private static final int DONE_LIMIT = 300;
    private static final long MAX_CARD_AGE_SEC = 30L * 24 * 3600;
    private static final long ACTION_DELAY_MS = 1200L;
    private static final String DEFAULT_COMMENT = "参与抽奖";

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private AutoLotteryManager() {
    }

    public static boolean isEnabled() {
        return SharedPreferencesUtil.getBoolean(PREF_ENABLE, true);
    }

    private static boolean isLoggedIn() {
        return SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0
                && !TextUtils.isEmpty(SharedPreferencesUtil.getString(SharedPreferencesUtil.access_key, ""));
    }

    public static String commentContent() {
        String s = SharedPreferencesUtil.getString(PREF_COMMENT, DEFAULT_COMMENT);
        return TextUtils.isEmpty(s.trim()) ? DEFAULT_COMMENT : s.trim();
    }

    /** 启动时调用：满足条件则后台跑一次（节流：2 小时一次）。 */
    public static void triggerIfNeeded() {
        if (!isEnabled() || !isLoggedIn()) return;
        long now = System.currentTimeMillis();
        long last = SharedPreferencesUtil.getLong(PREF_LAST_RUN, 0L);
        if (last > 0 && now - last < RUN_INTERVAL_MS) return;
        if (!RUNNING.compareAndSet(false, true)) return;
        SharedPreferencesUtil.putLong(PREF_LAST_RUN, now);
        CenterThreadPool.run(() -> {
            try {
                String summary = runNow();
                if (summary != null) MsgUtil.showMsgLong(summary);
            } catch (Throwable t) {
                Log.w(TAG, "run failed", t);
            } finally {
                RUNNING.set(false);
            }
        });
    }

    /**
     * 立即执行一轮扫描 + 参与（阻塞，需在工作线程调用；设置页的「立即执行」也可以复用）。
     *
     * @return 参与摘要；本轮什么都没做时返回 null
     */
    public static String runNow() {
        if (!isEnabled()) return null;
        if (!isLoggedIn()) return null;
        LotteryApi.Page page;
        try {
            page = LotteryApi.loadPage("", SCAN_PAGES);
        } catch (Throwable t) {
            Log.w(TAG, "scan feed failed: " + t);
            return null;
        }

        JSONObject done = loadDone();
        int joined = 0;
        List<String> failed = new ArrayList<>();

        for (LotteryCard card : page.cards) {
            if (card == null || TextUtils.isEmpty(card.dynamicId)) continue;
            if (card.status != LotteryApi.STATUS_RUNNING) continue;
            if (card.pubTs > 0 && System.currentTimeMillis() / 1000L - card.pubTs > MAX_CARD_AGE_SEC) continue;
            if (done.has(card.dynamicId)) continue;

            List<String> actions = parseActions(card.content);
            if (actions.isEmpty()) {
                putDone(done, card.dynamicId, nowSec() + "|无明确参与动作，跳过");
                continue;
            }
            if (!reserveDailyQuota()) break;

            StringBuilder result = new StringBuilder();
            boolean anyFail = false;
            for (int i = 0; i < actions.size(); i++) {
                if (i > 0) sleep(ACTION_DELAY_MS);
                String act = actions.get(i);
                AutoLotteryApi.Result r = execute(act, card);
                if (i > 0) result.append(' ');
                result.append(actionLabel(act)).append(r.ok() ? "✓" : "✗" + r);
                if (!r.ok()) {
                    anyFail = true;
                    failed.add(actionLabel(act) + ":" + r.code);
                }
            }
            putDone(done, card.dynamicId, nowSec() + "|" + result);
            joined++;
            Log.i(TAG, "joined " + card.dynamicId + " " + result);
            saveDone(done);
        }
        saveDone(done);

        if (joined == 0) return null;
        String msg = "自动抽奖：已参与 " + joined + " 条抽奖动态";
        if (!failed.isEmpty()) msg += "（部分动作失败：" + failed.get(0) + "）";
        return msg;
    }

    private static void putDone(JSONObject done, String id, String value) {
        try {
            done.put(id, value);
        } catch (Throwable t) {
            Log.w(TAG, "putDone failed", t);
        }
    }

    /** 测试/设置页使用：清空去重与每日计数，让下一轮重新扫描全部动态。 */
    public static void resetHistory() {
        SharedPreferencesUtil.putString(PREF_DONE, "{}");
        SharedPreferencesUtil.putLong(PREF_LAST_RUN, 0L);
        SharedPreferencesUtil.putInt(PREF_DAY_COUNT, 0);
        SharedPreferencesUtil.putString(PREF_DAY, "");
    }

    /** 已参与/跳过的条数（给设置页展示用）。 */
    public static int historySize() {
        return loadDone().length();
    }

    // ------------------------------------------------------------------ 正文动作解析

    /**
     * 从抽奖动态正文里解析要求做的动作，顺序固定为：关注 → 点赞 → 转发 → 评论。
     * 先剔除「无需关注 / 不用转发 / 已点赞」之类的否定/已完成表达，避免误判。
     */
    public static List<String> parseActions(String content) {
        List<String> actions = new ArrayList<>();
        if (TextUtils.isEmpty(content)) return actions;
        String s = content.replaceAll("(无需|不用|不必|不需要|免)(关注|点赞|转发|评论|留言)", " ")
                .replaceAll("已(关注|点赞|转发|评论|留言)", " ");
        if (s.contains("关注")) actions.add("follow");
        if (s.contains("点赞") || s.contains("点个赞") || s.contains("赞评") || s.contains("赞转")) actions.add("like");
        if (s.contains("转发") || s.contains("分享动态")) actions.add("repost");
        if (s.contains("评论") || s.contains("留言")) actions.add("comment");
        return actions;
    }

    private static AutoLotteryApi.Result execute(String action, LotteryCard card) {
        switch (action) {
            case "follow":
                return AutoLotteryApi.follow(card.ownerMid);
            case "like":
                return AutoLotteryApi.like(parseId(card.dynamicId));
            case "repost":
                return AutoLotteryApi.repost(parseId(card.dynamicId), "转发动态");
            case "comment":
                return AutoLotteryApi.comment(parseId(card.dynamicId), commentContent());
            default:
                return new AutoLotteryApi.Result(-1, "未知动作");
        }
    }

    private static long parseId(String dynamicId) {
        try {
            return Long.parseLong(dynamicId.trim());
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String actionLabel(String act) {
        switch (act) {
            case "follow":
                return "关注";
            case "like":
                return "点赞";
            case "repost":
                return "转发";
            case "comment":
                return "评论";
            default:
                return act;
        }
    }

    // ------------------------------------------------------------------ 去重 / 每日上限

    private static JSONObject loadDone() {
        try {
            String raw = SharedPreferencesUtil.getString(PREF_DONE, "");
            if (!TextUtils.isEmpty(raw)) return new JSONObject(raw);
        } catch (Throwable ignored) {
        }
        return new JSONObject();
    }

    private static void saveDone(JSONObject done) {
        try {
            if (done.length() > DONE_LIMIT) {
                // 超出上限时按时间戳淘汰最旧的记录
                List<String> ids = new ArrayList<>();
                List<Long> tsList = new ArrayList<>();
                Iterator<String> it = done.keys();
                while (it.hasNext()) {
                    String id = it.next();
                    ids.add(id);
                    tsList.add(parseTs(done.optString(id, "")));
                }
                Integer[] order = new Integer[ids.size()];
                for (int i = 0; i < order.length; i++) order[i] = i;
                java.util.Arrays.sort(order, (a, b) -> Long.compare(tsList.get(a), tsList.get(b)));
                int remove = done.length() - DONE_LIMIT;
                for (int i = 0; i < remove; i++) done.remove(ids.get(order[i]));
            }
            SharedPreferencesUtil.putString(PREF_DONE, done.toString());
        } catch (Throwable t) {
            Log.w(TAG, "saveDone failed", t);
        }
    }

    private static long parseTs(String v) {
        try {
            int idx = v.indexOf('|');
            return Long.parseLong(idx > 0 ? v.substring(0, idx) : v);
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static boolean reserveDailyQuota() {
        String today = todayKey();
        String day = SharedPreferencesUtil.getString(PREF_DAY, "");
        int count = SharedPreferencesUtil.getInt(PREF_DAY_COUNT, 0);
        if (!today.equals(day)) {
            day = today;
            count = 0;
        }
        if (count >= DAILY_LIMIT) return false;
        SharedPreferencesUtil.putString(PREF_DAY, day);
        SharedPreferencesUtil.putInt(PREF_DAY_COUNT, count + 1);
        return true;
    }

    private static String todayKey() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1) + "-" + c.get(Calendar.DAY_OF_MONTH);
    }

    private static long nowSec() {
        return System.currentTimeMillis() / 1000L;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
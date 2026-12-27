package com.RobinNotBad.BiliClient.util;

import android.content.Context;
import android.util.Log;
import android.util.Pair;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity;
import com.RobinNotBad.BiliClient.activity.live.RecommendLiveActivity;
import com.RobinNotBad.BiliClient.activity.video.PreciousActivity;
import com.RobinNotBad.BiliClient.api.AppInfoApi;
import com.RobinNotBad.BiliClient.api.DynamicApi;

import org.json.JSONException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * wjbili 0.6.0 版本差异桥（复杂版实现）。
 *
 * <p>复杂版 = 简单版全部功能 + 直播 / 弹幕（0.1.0 第二轮前）+ 0.2.0 删掉的动态、入站必刷、追番、
 * 创作中心、大会员、公告、教程、更新检查。这里放两部分：
 * <ul>
 *   <li>菜单项 / 默认排序 / 启动检查等「main 需要感知复杂版存在」的钩子；</li>
 *   <li>其余复杂版专属页面直接以 src/complex 下同包同名类覆盖 main（PlayerActivity、SearchActivity、
 *       MySpaceActivity、UserInfoActivity、VideoInfoFragment、SettingMainActivity、BiliTerminal…）。</li>
 * </ul>
 */
public final class FlavorExtras {

    private static final String TAG = "wjbili-flavor";

    public static final boolean COMPLEX = true;

    private FlavorExtras() {
    }

    /** 复杂版多一些菜单项：入站必刷（main 已有页面）、直播、动态。 */
    public static void registerMenuEntries(Map<String, Pair<String, Class<? extends InstanceActivity>>> map,
                                           Map<String, Integer> icons) {
        // 按显示顺序重建，保持 LinkedHashMap 的展示/排序顺序与 0.1.0 一致：
        // 推荐, 热门, 入站必刷, 直播, 搜索, 动态, 我的, 消息, 缓存, 设置
        Pair<String, Class<? extends InstanceActivity>> recommend = map.remove("recommend");
        Pair<String, Class<? extends InstanceActivity>> popular = map.remove("popular");
        Pair<String, Class<? extends InstanceActivity>> search = map.remove("search");
        Pair<String, Class<? extends InstanceActivity>> myspace = map.remove("myspace");
        Pair<String, Class<? extends InstanceActivity>> message = map.remove("message");
        Pair<String, Class<? extends InstanceActivity>> local = map.remove("local");
        Pair<String, Class<? extends InstanceActivity>> settings = map.remove("settings");

        map.clear();
        if (recommend != null) map.put("recommend", recommend);
        if (popular != null) map.put("popular", popular);
        map.put("precious", new Pair<>("入站必刷", PreciousActivity.class));
        map.put("live", new Pair<>("直播", RecommendLiveActivity.class));
        if (search != null) map.put("search", search);
        map.put("dynamic", new Pair<>("动态", DynamicActivity.class));
        if (myspace != null) map.put("myspace", myspace);
        if (message != null) map.put("message", message);
        if (local != null) map.put("local", local);
        if (settings != null) map.put("settings", settings);

        icons.put("precious", R.drawable.icon_play_16);
        icons.put("live", R.drawable.icon_live);
        icons.put("dynamic", R.drawable.icon_dynamic);
    }

    public static void insertDefaultOrder(List<String> order) {
        int searchIdx = order.indexOf("search");
        if (searchIdx >= 0) {
            order.add(searchIdx + 1, "dynamic");
        } else {
            order.add("dynamic");
        }
        int popularIdx = order.indexOf("popular");
        if (popularIdx >= 0) {
            order.add(popularIdx + 1, "live");
            order.add(popularIdx + 1, "precious");
        } else {
            order.add(0, "live");
            order.add(0, "precious");
        }
    }

    public static void filterGuestMenu(List<String> btnList) {
        btnList.remove("dynamic");
    }

    /** 复杂版保留 0.1.0 的启动检查：动态未读 + 检查更新（对齐 0.2.0 之前的 BiliTerminal）。 */
    public static void onAppInit(Context ctx) {
        if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.DYNAMIC_UPDATE_CHECK_ENABLE, true)
                && SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0) {
            CenterThreadPool.run(() -> {
                try {
                    long updateBaseline = SharedPreferencesUtil.getLong("dynamic_update_baseline", 0);
                    int updateNum = DynamicApi.checkDynamicUpdate("all", updateBaseline);
                    SharedPreferencesUtil.putInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, updateNum);
                } catch (IOException | JSONException e) {
                    SharedPreferencesUtil.putInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0);
                } catch (Throwable t) {
                    Log.w(TAG, "checkDynamicUpdate failed", t);
                }
            });
        }

        if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.AUTO_CHECK_UPDATE_ENABLE, true)) {
            CenterThreadPool.run(() -> {
                try {
                    AppInfoApi.check(ctx);
                } catch (Throwable t) {
                    Logu.e("AppInfoApi.check: 检查更新失败 - " + t.getMessage());
                }
            });
        }
    }

    public static String editionName() {
        return "全功能版";
    }
}
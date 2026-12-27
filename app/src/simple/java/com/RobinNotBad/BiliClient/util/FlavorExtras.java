package com.RobinNotBad.BiliClient.util;

import android.content.Context;
import android.util.Pair;

import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;

import java.util.List;
import java.util.Map;

/**
 * wjbili 0.6.0 版本差异桥（简单版实现）。
 *
 * <p>主源码（main）只能引用两个 flavor 都存在的东西，所以「简单版 / 复杂版」的差异统一收口在这里：
 * simple / complex 各有一份同包同名的 {@code FlavorExtras}，main 里的调用点不用改。
 * 简单版什么都不加：只有 0.5.0 的推荐 / 热门 / 搜索 / 我的 / 消息 / 缓存 / 设置 + 自动抽奖 + 账号密码登录。
 */
public final class FlavorExtras {

    public static final boolean COMPLEX = false;

    private FlavorExtras() {
    }

    /** 复杂版在 {@code MenuActivity.btnNames} 里追加的菜单项（简单版无）。 */
    public static void registerMenuEntries(Map<String, Pair<String, Class<? extends InstanceActivity>>> map,
                                           Map<String, Integer> icons) {
    }

    /** 复杂版把额外菜单项插入默认排序（简单版无）。 */
    public static void insertDefaultOrder(List<String> order) {
    }

    /** 未登录时移除只对登录用户有意义的菜单项（简单版无需处理）。 */
    public static void filterGuestMenu(List<String> btnList) {
    }

    /** 应用启动时的版本专属初始化（复杂版：动态未读检查 / 检查更新）。 */
    public static void onAppInit(Context ctx) {
    }

    /** 版本名后缀，用于设置页 / 关于页展示。 */
    public static String editionName() {
        return "最轻量版";
    }
}
package com.RobinNotBad.BiliClient.activity;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Process;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.util.Pair;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;

import com.RobinNotBad.BiliClient.BiliTerminal;
import com.RobinNotBad.BiliClient.BuildConfig;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.BaseActivity;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.activity.message.MessageActivity;
import com.RobinNotBad.BiliClient.activity.search.SearchActivity;
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity;
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity;
import com.RobinNotBad.BiliClient.activity.user.MySpaceActivity;
import com.RobinNotBad.BiliClient.activity.video.PopularActivity;
import com.RobinNotBad.BiliClient.activity.video.RecommendActivity;
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity;
import com.RobinNotBad.BiliClient.util.FlavorExtras;
import com.RobinNotBad.BiliClient.util.MotionUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.RobinNotBad.BiliClient.util.ToolsUtil;
import com.bumptech.glide.Glide;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

//菜单页面
//2023-07-14
//2026-12 界面焕新（0.5.0）：卡片式菜单项 + 图标底座 + 当前页高亮 + 未读角标 + 品牌头部

public class MenuActivity extends BaseActivity {

    private String from;
    /** 带未读角标的菜单项（消息；复杂版还有动态） */
    private final Map<String, TextView> badges = new HashMap<>();

    /**
     * 在排序设置和Splash中使用到的，
     * 需要使用排序，故用了LinkedHashMap
     * 请不要让它的顺序被打乱（
     */
    public static final Map<String, Pair<String, Class<? extends InstanceActivity>>> btnNames = new LinkedHashMap<>() {{
        put("recommend", new Pair<>("推荐", RecommendActivity.class));
        put("popular", new Pair<>("热门", PopularActivity.class));
        put("search", new Pair<>("搜索", SearchActivity.class));
        // wjbili 0.6.0：界面端抽奖入口已移除，改为后台自动抽奖（见 AutoLotteryManager）
        put("myspace", new Pair<>("我的", MySpaceActivity.class));
        put("message", new Pair<>("消息", MessageActivity.class));
        put("local", new Pair<>("缓存", LocalListActivity.class));
        put("settings", new Pair<>("设置", SettingMainActivity.class));
    }};

    /** 菜单项左侧图标（全部复用现有矢量图，不新增位图资源） */
    private static final Map<String, Integer> btnIcons = new HashMap<String, Integer>() {{
        put("recommend", R.drawable.icon_home);
        put("popular", R.drawable.icon_star);
        put("search", R.drawable.icon_search);
        put("myspace", R.drawable.icon_person);
        put("message", R.drawable.icon_reply);
        put("local", R.drawable.icon_download);
        put("settings", R.drawable.icon_setting);
        put("login", R.drawable.icon_person);
        put("exit", R.drawable.icon_logout);
    }};

    static {
        // 复杂版在这里追加：入站必刷 / 直播 / 动态（简单版为空实现）
        FlavorExtras.registerMenuEntries(btnNames, btnIcons);
    }

    long time;

    @SuppressLint({"MissingInflatedId", "InflateParams"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_menu);

        time = System.currentTimeMillis();
        Log.e("debug", "MenuActivity onCreate: " + time);

        Intent intent = getIntent();
        from = intent.getStringExtra("from");
        if (from != null) {
            Log.d("debug-menu", from);
            if (btnNames.containsKey(from))
                setPageName(Objects.requireNonNull(btnNames.get(from)).first);
        }

        findViewById(R.id.top).setOnClickListener(view -> finish());

        List<String> btnList;

        String sortConf = SharedPreferencesUtil.getString(SharedPreferencesUtil.MENU_SORT, "");
        Log.e("debug_sort", sortConf);

        if (!TextUtils.isEmpty(sortConf)) {
            String[] splitName = sortConf.split(";");
            if (splitName.length != btnNames.size()) {
                btnList = getDefaultSortList();
            } else {
                btnList = new ArrayList<>();
                for (String name : splitName) {
                    if (!btnNames.containsKey(name)) {
                        btnList = getDefaultSortList();
                        break;
                    } else {
                        btnList.add(name);
                    }
                }
            }
        } else {
            btnList = getDefaultSortList();
        }

        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0) {
            btnList.add(0, "login");
            btnList.remove("message");
            btnList.remove("myspace");
            FlavorExtras.filterGuestMenu(btnList);
        }

        if (!SharedPreferencesUtil.getBoolean("menu_popular", true)) btnList.remove("popular");
        if (!SharedPreferencesUtil.getBoolean("menu_precious", FlavorExtras.COMPLEX)) btnList.remove("precious");
        if (!SharedPreferencesUtil.getBoolean("menu_live", true)) btnList.remove("live");

        btnList.add("exit"); //如果你希望用户手动把退出按钮排到第一个（

        LinearLayout layout = findViewById(R.id.menu_layout);
        layout.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (String btn : btnList) {
            layout.addView(buildMenuItem(btn));
        }

        // 入场错峰（淡入 + 轻微上移）；系统关闭动画时直接落到终态
        layout.post(() -> MotionUtil.staggerIn(
                layout,
                getResources().getInteger(R.integer.motion_entry_stagger_ms),
                getResources().getInteger(R.integer.motion_medium_ms),
                getResources().getInteger(R.integer.motion_entry_max_items)));

        Log.e("debug", "MenuActivity onCreate in: " + (System.currentTimeMillis() - time));
    }

    /** 顶部品牌区：品牌名 + 版本 / 登录状态，替代原来光秃秃的一列按钮 */
    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(8), dp(2), dp(8), dp(8));

        TextView title = new TextView(this);
        SpannableStringBuilder brand = new SpannableStringBuilder("哔哩终端");
        brand.setSpan(new ForegroundColorSpan(color(R.color.pink)), 0, 2, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        brand.setSpan(new ForegroundColorSpan(color(R.color.text_primary)), 2, 4, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(brand);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setIncludeFontPadding(false);
        header.addView(title);

        TextView subtitle = new TextView(this);
        long mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0);
        String state = mid != 0 ? ("已登录 · UID " + mid) : "未登录 · 选择「登录」可扫码或账号登录";
        subtitle.setText("v" + BuildConfig.VERSION_NAME + " · " + state);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setTextColor(color(R.color.text_tertiary));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        header.addView(subtitle, subLp);

        return header;
    }

    /** 单个菜单项：圆角卡片 + 图标底座 + 标题 + 未读角标 + 右箭头 */
    private View buildMenuItem(final String btn) {
        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(8);
        card.setLayoutParams(cardLp);
        card.setClickable(true);
        card.setFocusable(true);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(12), dp(8), dp(8), dp(8));

        boolean active = btn.equals(from);
        if (active) {
            // 当前所在页面：除了图标底座高亮，再给卡片一圈粉色描边
            card.setStrokeColor(color(R.color.stroke_focus));
            card.setStrokeWidth(dp(1));
        }

        ImageView icon = new ImageView(this);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        icon.setLayoutParams(iconLp);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(dp(7), dp(7), dp(7), dp(7));
        icon.setBackgroundResource(active ? R.drawable.bg_icon_tile_active : R.drawable.bg_icon_tile);
        Integer iconRes = btnIcons.get(btn);
        if (iconRes != null) icon.setImageResource(iconRes);
        icon.setImageTintList(ColorStateList.valueOf(color(active ? R.color.white : R.color.pink)));
        icon.setContentDescription(null);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon);

        TextView label = new TextView(this);
        label.setText(displayName(btn));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setTextColor(color(R.color.text_primary));
        if (active) label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = dp(12);
        row.addView(label, labelLp);

        if ("message".equals(btn) || "dynamic".equals(btn)) {
            TextView badge = new TextView(this);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            badge.setTextColor(color(R.color.white));
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            badge.setMinWidth(dp(20));
            badge.setPadding(dp(6), 0, dp(6), 0);
            badge.setBackgroundResource(R.drawable.bg_count_badge);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(20));
            badgeLp.rightMargin = dp(4);
            row.addView(badge, badgeLp);
            badges.put(btn, badge);
            refreshBadge(btn);
        }

        ImageView arrow = new ImageView(this);
        arrow.setLayoutParams(new LinearLayout.LayoutParams(dp(16), dp(16)));
        arrow.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        arrow.setImageResource(R.drawable.arrow_forward);
        arrow.setImageTintList(ColorStateList.valueOf(color(R.color.text_tertiary)));
        arrow.setContentDescription(null);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow);

        card.addView(row);
        card.setOnClickListener(view -> killAndJump(btn));
        return card;
    }

    /** 菜单项文案；消息/动态把未读数放进右侧角标，不再拼接在文字后面 */
    private String displayName(String btn) {
        switch (btn) {
            case "exit":
                return "退出";
            case "login":
                return "登录";
            default:
                return Objects.requireNonNull(btnNames.get(btn)).first;
        }
    }

    private void refreshBadge(String btn) {
        TextView badge = badges.get(btn);
        if (badge == null) return;
        int count;
        if ("dynamic".equals(btn)) {
            count = FlavorExtras.COMPLEX
                    ? SharedPreferencesUtil.getInt(SharedPreferencesUtil.DYNAMIC_UPDATE_NUM, 0) : 0;
        } else {
            count = SharedPreferencesUtil.getInt(SharedPreferencesUtil.MESSAGE_UPDATE_NUM, 0);
        }
        if (count > 0) {
            badge.setText(count > 99 ? "99+" : String.valueOf(count));
            badge.setVisibility(View.VISIBLE);
        } else {
            badge.setVisibility(View.GONE);
        }
    }

    private void refreshMessageBadge() {
        for (String btn : badges.keySet()) refreshBadge(btn);
    }

    private int dp(float v) {
        return ToolsUtil.dp2px(v);
    }

    private int color(int res) {
        return ContextCompat.getColor(this, res);
    }

    @Override
    protected void onStart() {
        super.onStart();
        Log.e("debug", "MenuActivity onStart in: " + (System.currentTimeMillis() - time));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.e("debug", "MenuActivity onResume in: " + (System.currentTimeMillis() - time));
        refreshMessageBadge();
    }

    private void killAndJump(String name) {
        if (btnNames.containsKey(name) && !Objects.equals(name, from)) {
            InstanceActivity instance = BiliTerminal.getInstanceActivityOnTop();
            if (instance != null && instance.getLifecycle().getCurrentState() != Lifecycle.State.DESTROYED)
                instance.finish();

            Intent intent = new Intent();
            intent.setClass(MenuActivity.this, Objects.requireNonNull(btnNames.get(name)).second);
            intent.putExtra("from", name);
            startActivity(intent);
            Glide.get(BiliTerminal.context).clearMemory();
        } else {
            switch (name) {
                case "exit": //退出按钮
                    InstanceActivity instance = BiliTerminal.getInstanceActivityOnTop();
                    if (instance != null && !instance.isDestroyed()) instance.finish();
                    Process.killProcess(Process.myPid());
                    break;
                case "login": //登录按钮
                    Intent intent = new Intent();
                    intent.setClass(MenuActivity.this, LoginActivity.class);
                    startActivity(intent);
                    break;
            }
        }
        finish();
    }

    private List<String> getDefaultSortList() {
        List<String> list = new ArrayList<String>() {{
            add("recommend");
            add("popular");
            add("search");
            add("myspace");
            add("message");
            add("local");
            add("settings");
        }};
        // 复杂版在默认排序里插入：入站必刷 / 直播 / 动态（简单版为空实现）
        FlavorExtras.insertDefaultOrder(list);
        return list;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) finish();
        return super.onKeyDown(keyCode, event);
    }
}
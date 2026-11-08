# -*- coding: utf-8 -*-
"""wjbili 第三轮：清理已删功能的残留引用 + 精简入口。每个替换都校验命中数。"""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
J = os.path.join(ROOT, "app", "src", "main", "java", "com", "RobinNotBad", "BiliClient")
WARN = []


def load(rel):
    with open(os.path.join(J, rel), "r", encoding="utf-8") as f:
        return f.read().replace("\r\n", "\n")


def save(rel, s):
    with open(os.path.join(J, rel), "w", encoding="utf-8", newline="\n") as f:
        f.write(s)


def rep(s, old, new, tag, expect=1):
    n = s.count(old)
    if n != expect:
        WARN.append("%s: expected %d hit(s), got %d" % (tag, expect, n))
    return s.replace(old, new)


def cut(s, a, b, tag):
    if a not in s or b not in s or s.index(b) <= s.index(a):
        WARN.append("%s: anchor missing (a=%s b=%s)" % (tag, a in s, b in s))
        return s
    return s[:s.index(a)] + s[s.index(b):]


def drop_lines(s, needles, tag):
    lines = s.splitlines(keepends=True)
    kept, hits = [], 0
    for l in lines:
        if any(n in l for n in needles):
            hits += 1
            continue
        kept.append(l)
    if hits != len(needles):
        WARN.append("%s: dropped %d lines, expected %d" % (tag, hits, len(needles)))
    return "".join(kept)


def edit(rel, fn):
    s = load(rel)
    s = fn(s)
    save(rel, s)


# ---------- BaseActivity ----------
edit("activity/base/BaseActivity.java", lambda s: drop_lines(s, [
    "import static com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity.getRelayDynamicLauncher;",
    "relayDynamicLauncher = getRelayDynamicLauncher(this)",
], "BaseActivity"))

# ---------- BiliTerminal ----------
def f_biliterminal(s):
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.api.DynamicApi;",
        "import com.RobinNotBad.BiliClient.api.AppInfoApi;",
    ], "BiliTerminal.imports")
    s = cut(s,
            "            if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.DYNAMIC_UPDATE_CHECK_ENABLE, true)",
            "            if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.MESSAGE_UPDATE_CHECK_ENABLE, true)",
            "BiliTerminal.dynamic-check")
    s = cut(s,
            "            // 启动时检查应用更新",
            "        }\n    }\n\n    public static void setInstance",
            "BiliTerminal.auto-update")
    return s
edit("BiliTerminal.java", f_biliterminal)

# ---------- MenuActivity ----------
def f_menu(s):
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity;",
        "import com.RobinNotBad.BiliClient.activity.video.PreciousActivity;",
        "    private MaterialButton dynamicButton;",
        '            btnList.remove("dynamic");',
        'if (!SharedPreferencesUtil.getBoolean("menu_precious", false))',
        'if (!SharedPreferencesUtil.getBoolean("menu_live", false))',
    ], "MenuActivity.lines")
    s = rep(s,
        '        put("precious", new Pair<>("入站必刷", PreciousActivity.class));\n'
        '        put("search", new Pair<>("搜索", SearchActivity.class));\n'
        '        put("dynamic", new Pair<>("动态", DynamicActivity.class));\n',
        '        put("search", new Pair<>("搜索", SearchActivity.class));\n',
        "MenuActivity.btnNames")
    s = cut(s, '                case "dynamic":\n', '                case "message":\n', "MenuActivity.switch-dynamic")
    s = cut(s, '        if (dynamicButton != null) {\n', '        if (messageButton != null) {\n', "MenuActivity.onResume-dynamic")
    s = rep(s,
        '            add("precious");\n'
        '            add("live");\n'
        '            add("search");\n'
        '            add("dynamic");\n'
        '            add("myspace");\n',
        '            add("search");\n'
        '            add("lottery");\n'
        '            add("myspace");\n',
        "MenuActivity.defaultSort")
    return s
edit("activity/MenuActivity.java", f_menu)

# ---------- SplashActivity ----------
def f_splash(s):
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.activity.settings.setup.SetupUIActivity;",
        "import com.RobinNotBad.BiliClient.api.AppInfoApi;",
        "CenterThreadPool.run(() -> AppInfoApi.check(SplashActivity.this));",
    ], "Splash.imports")
    s = rep(s,
        "if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.setup, false)) {//判断是否设置完成",
        "if (true) { // wjbili: 移除首次引导 / 公告，直接进首页",
        "Splash.setup-if")
    s = rep(s,
        '            } else {\n'
        '                Intent intent = new Intent();\n'
        '                intent.setClass(SplashActivity.this, SetupUIActivity.class);   //没登录，去初次设置\n'
        '                startActivity(intent);\n'
        '                interruptSplash();\n'
        '                finish();\n'
        '            }\n',
        '            }\n',
        "Splash.else")
    s = rep(s,
        'if (SharedPreferencesUtil.getBoolean("setup", false)) {',
        'if (true) {',
        "Splash.catch-setup")
    return s
edit("activity/SplashActivity.java", f_splash)

# ---------- UserInfoActivity: 整体重写为两个 tab ----------
save("activity/user/info/UserInfoActivity.java", '''package com.RobinNotBad.BiliClient.activity.user.info;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.viewpager.widget.ViewPager;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.BaseActivity;
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter;

import java.util.ArrayList;
import java.util.List;

//用户信息页面（wjbili: 动态 tab 已移除）

public class UserInfoActivity extends BaseActivity {

    @SuppressLint({"MissingInflatedId", "InflateParams"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_simple_viewpager);

        long mid = getIntent().getLongExtra("mid", 114514);
        setPageName("用户信息");

        ViewPager viewPager = findViewById(R.id.viewPager);
        List<Fragment> fragmentList = new ArrayList<>();
        fragmentList.add(UserVideoFragment.newInstance(mid));
        fragmentList.add(UserArticleFragment.newInstance(mid));
        viewPager.setOffscreenPageLimit(fragmentList.size());
        viewPager.setAdapter(new ViewPagerFragmentAdapter(getSupportFragmentManager(), fragmentList));
        findViewById(R.id.loading).setVisibility(View.GONE);
    }
}
''')

# ---------- OpusInfoActivity ----------
def f_opus(s):
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.activity.dynamic.DynamicInfoActivity;",
    ], "Opus.import")
    s = rep(s,
        '                    if (opus.type == Opus.TYPE_DYNAMIC_OLD_STYLE) {\n'
        '                        Intent intent1 = new Intent(this, DynamicInfoActivity.class);\n'
        '                        intent1.putExtra("id", oid);\n'
        '                        intent1.putExtra("seekReply", seek_reply);\n'
        '                        startActivity(intent1);\n'
        '                        finish();\n'
        '                        return;\n'
        '                    }\n\n',
        '', "Opus.dynamic-branch")
    return s
edit("activity/article/OpusInfoActivity.java", f_opus)

# ---------- TerminalContext ----------
def f_tc(s):
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.api.DynamicApi;",
        "import com.RobinNotBad.BiliClient.model.Dynamic;",
    ], "TerminalContext.imports")
    s = cut(s, "    private Result<Dynamic> fetchDynamic(", "    // wjbili: 直播详情页", "TerminalContext.fetchDynamic")
    s = cut(s, "    public LiveData<Result<Dynamic>> getDynamicById(", "    public LiveData<Result<Opus>> getOpusById(", "TerminalContext.getDynamicById")
    return s
edit("util/TerminalContext.java", f_tc)

# ---------- VideoInfoFragment ----------
def f_vif(s):
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.activity.dynamic.send.SendDynamicActivity;",
        "import com.RobinNotBad.BiliClient.api.DynamicApi;",
    ], "VideoInfoFragment.imports")
    s = cut(s, "    // 其实我不会用", "    private PlayerData playerData;", "VideoInfoFragment.launcher")
    s = rep(s,
        '        //转发\n'
        '        relay.setOnClickListener((view1) -> {\n'
        '            Intent intent = new Intent();\n'
        '            intent.setClass(requireContext(), SendDynamicActivity.class);\n'
        '            writeDynamicLauncher.launch(intent);\n'
        '        });\n',
        '        // wjbili: 动态转发已移除，点击改为复制视频链接\n'
        '        relay.setOnClickListener((view1) -> {\n'
        '            StringUtil.copyText(requireContext(), "https://www.bilibili.com/" + videoInfo.bvid);\n'
        '            MsgUtil.showMsg("视频完整链接已复制");\n'
        '        });\n',
        "VideoInfoFragment.relay")
    return s
edit("activity/video/info/VideoInfoFragment.java", f_vif)

# ---------- UserVideoAdapter ----------
def f_uva(s):
    s = drop_lines(s, ["import com.RobinNotBad.BiliClient.adapter.dynamic.DynamicHolder;"], "UserVideoAdapter.import")
    s = rep(s,
        '        if (holder instanceof DynamicHolder)\n'
        '            ((DynamicHolder) holder).extraCard.removeAllViews();\n',
        '', "UserVideoAdapter.onViewRecycled")
    return s
edit("adapter/video/UserVideoAdapter.java", f_uva)

# ---------- AppInfoApi: 清空公告/更新弹窗链 ----------
def f_appinfo(s):
    s = drop_lines(s, ["import com.RobinNotBad.BiliClient.model.Announcement;"], "AppInfoApi.import")
    s = cut(s, "    public static void check(Context context) {", "    public static final ArrayList<String> customHeaders", "AppInfoApi.check")
    s = cut(s, "    public static void checkAnnouncement()", "    public static ArrayList<Announcement> getAnnouncementList()", "AppInfoApi.checkAnnouncement")
    s = cut(s, "    public static ArrayList<Announcement> getAnnouncementList()", "    public static ApiResult uploadStack(", "AppInfoApi.getAnnouncementList")
    s = rep(s, "public class AppInfoApi {\n",
            "public class AppInfoApi {\n"
            "    // wjbili: 公告 / 免责声明 / 更新弹窗 / 自动检查更新已全部移除\n"
            "    public static void check(Context context) {\n"
            "    }\n\n",
            "AppInfoApi.empty-check")
    return s
edit("api/AppInfoApi.java", f_appinfo)

# ---------- BangumiApi: 删除追番列表接口 ----------
edit("api/BangumiApi.java", lambda s: cut(
    s, "    public static int getFollowingList(", "    //获取番剧信息", "BangumiApi.getFollowingList"))

# ---------- MySpaceActivity: 隐藏追番/创作中心/大会员卡片 ----------
def f_myspace(s):
    s = rep(s,
        '                        bangumi.setOnClickListener(view -> {\n'
        '                            Intent intent = new Intent();\n'
        '                            intent.setClass(MySpaceActivity.this, FollowingBangumisActivity.class);\n'
        '                            startActivity(intent);\n'
        '                        });\n',
        '                        bangumi.setVisibility(View.GONE);   // wjbili: 追番已移除\n',
        "MySpace.bangumi")
    s = rep(s,
        '                        creative.setOnClickListener(view -> {\n'
        '                            Intent intent = new Intent();\n'
        '                            intent.setClass(MySpaceActivity.this, CreativeCenterActivity.class);\n'
        '                            startActivity(intent);\n'
        '                        });\n'
        '                        if (!SharedPreferencesUtil.getBoolean("creative_enable", true))\n'
        '                            creative.setVisibility(View.GONE);\n',
        '                        creative.setVisibility(View.GONE);   // wjbili: 创作中心已移除\n',
        "MySpace.creative")
    s = rep(s,
        '                        vip.setOnClickListener(view -> {\n'
        '                            Intent intent = new Intent();\n'
        '                            intent.setClass(MySpaceActivity.this, VipActivity.class);\n'
        '                            startActivity(intent);\n'
        '                        });\n',
        '                        vip.setVisibility(View.GONE);   // wjbili: 大会员已移除\n',
        "MySpace.vip")
    return s
edit("activity/user/MySpaceActivity.java", f_myspace)

# ---------- SettingMainActivity: 隐藏检查更新/公告/教程入口 ----------
def f_settingmain(s):
    s = cut(s, "            //检查更新\n", "            //数据迁移\n", "SettingMain.checkupdate")
    s = cut(s, "            //公告列表\n", "            MaterialCardView test =", "SettingMain.announcement")
    s = drop_lines(s, [
        "import com.RobinNotBad.BiliClient.activity.settings.AnnouncementsActivity;",
        "import com.RobinNotBad.BiliClient.api.AppInfoApi;",
    ], "SettingMain.imports")
    return s
edit("activity/settings/SettingMainActivity.java", f_settingmain)

# ---------- SettingPrefActivity: 删无效开关 ----------
def f_pref(s):
    s = rep(s,
        '                add(new SettingSection("switch", "创作中心", "creative_enable", getString(R.string.desc_creative_enable),\n'
        '                        "true"));\n', '', "Pref.creative")
    s = rep(s,
        '                add(new SettingSection("switch", "新动态数量检查", SharedPreferencesUtil.DYNAMIC_UPDATE_CHECK_ENABLE,\n'
        '                        getString(R.string.desc_dynamic_update_check_enable), "true"));\n', '', "Pref.dynamic")
    s = rep(s,
        '                add(new SettingSection("switch", "夜深了", SharedPreferencesUtil.NIGHT_REMINDER_ENABLE,\n'
        '                        getString(R.string.desc_night_reminder), "true"));\n', '', "Pref.night")
    return s
edit("activity/settings/SettingPrefActivity.java", f_pref)

# ---------- SettingMenuActivity: 删直播开关 ----------
def f_settingmenu(s):
    s = rep(s, "    private SwitchMaterial menu_popular, menu_live, menu_precious;",
            "    private SwitchMaterial menu_popular, menu_precious;", "SettingMenu.field")
    s = rep(s,
        '            menu_live = findViewById(R.id.menu_live);\n'
        '            menu_live.setChecked(SharedPreferencesUtil.getBoolean("menu_live", false));\n\n',
        '', "SettingMenu.init")
    s = rep(s, '        SharedPreferencesUtil.putBoolean("menu_live", menu_live.isChecked());\n',
            '', "SettingMenu.save")
    return s
edit("activity/settings/SettingMenuActivity.java", f_settingmenu)

# ---------- SettingInfoActivity: 删直播游客开关 ----------
edit("activity/settings/SettingInfoActivity.java", lambda s: drop_lines(
    s, ['"live_by_guest"'], "SettingInfo.live"))

print("WARNINGS:", len(WARN))
for w in WARN:
    print("  -", w)
print("CLEANUP DONE")

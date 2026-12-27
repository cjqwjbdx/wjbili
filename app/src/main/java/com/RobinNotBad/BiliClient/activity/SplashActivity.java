package com.RobinNotBad.BiliClient.activity;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.util.Pair;
import android.widget.TextView;

import com.RobinNotBad.BiliClient.BiliTerminal;
import com.RobinNotBad.BiliClient.BuildConfig;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.activity.video.RecommendActivity;
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity;
import com.RobinNotBad.BiliClient.api.CookieRefreshApi;
import com.RobinNotBad.BiliClient.api.CookiesApi;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.FlavorExtras;
import com.RobinNotBad.BiliClient.util.MotionUtil;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Timer;
import java.util.TimerTask;

//启动页面
//一切的一切的开始

@SuppressLint("CustomSplashScreen")
public class SplashActivity extends Activity {

    private static final String TAG = "wjbili-splash";

    private TextView splashTextView;
    private int splashFrame;
    private Timer splashTimer;
    private String splashText = "欢迎使用\n哔哩终端";

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(BiliTerminal.getFitDisplayContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTheme(R.style.Theme_BiliClient);
        setContentView(R.layout.activity_splash);
        Log.e("debug", "进入应用");

        splashTextView = findViewById(R.id.splashText);
        TextView splashVersion = findViewById(R.id.splashVersion);
        splashVersion.setText("v" + BuildConfig.VERSION_NAME + (FlavorExtras.COMPLEX ? " · 全功能版" : " · 简单版"));
        splashText = SharedPreferencesUtil.getString("ui_splashtext", "欢迎使用\n哔哩终端");

        if (MotionUtil.isReducedMotion(this)) {
            // 系统关闭动画时直接显示完整欢迎语，不做打字机效果
            splashTextView.setText(splashText);
        } else {
            splashTimer = new Timer();
            splashTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    runOnUiThread(() -> showSplashText(splashFrame));
                    splashFrame++;
                    if (splashFrame > splashText.length()) this.cancel();
                }
            }, 100, 100);
        }

        // wjbili 0.3.1：启动跳转默认走主线程，不再依赖 CenterThreadPool 的全局协程 scope。
        // 该 scope 没有 SupervisorJob，任何一个后台协程抛未捕获异常都会取消整个 scope；
        // 之后从桌面再次点图标时，splash 的跳转任务会被静默丢弃，界面永远停在欢迎页黑屏。
        // bilimiao 模式下启动阶段没有任何网络请求，主线程直达首页完全足够。
        if (SharedPreferencesUtil.getBoolean("wjbili_app_api", true)) {
            goHome();
        } else {
            // 只有显式关闭 bilimiao 模式时才走原版 Cookie 刷新链（含网络请求，必须放后台）。
            CenterThreadPool.run(this::legacyStartup);
        }
    }

    /** 直达首页：菜单首项解析异常一律兜底到推荐页，保证任何情况下都能进应用。 */
    private void goHome() {
        String firstActivity = resolveFirstActivity();
        Class<? extends InstanceActivity> target = RecommendActivity.class;
        try {
            Pair<String, Class<? extends InstanceActivity>> pair = MenuActivity.btnNames.get(firstActivity);
            if (pair != null && pair.second != null) target = pair.second;
        } catch (Throwable t) {
            Log.e(TAG, "menu lookup failed", t);
        }

        Intent intent = new Intent(this, target);
        intent.putExtra("from", firstActivity);
        final Intent finalIntent = intent;

        interruptSplash();
        splashTextView.postDelayed(() -> {
            try {
                startActivity(finalIntent);
            } catch (Throwable t) {
                Log.e(TAG, "startActivity failed, fallback to RecommendActivity", t);
                try {
                    startActivity(new Intent(SplashActivity.this, RecommendActivity.class));
                } catch (Throwable ignored) {
                }
            }
            finish();
        }, 100);
    }

    /** 兼容旧版遗留的菜单排序（可能含已删除的 live / dynamic 等项），只取有效首项。 */
    private String resolveFirstActivity() {
        try {
            String sortConf = SharedPreferencesUtil.getString(SharedPreferencesUtil.MENU_SORT, "");
            if (!TextUtils.isEmpty(sortConf)) {
                for (String name : sortConf.split(";")) {
                    if (MenuActivity.btnNames.containsKey(name)) return name;
                }
            }
            for (String key : MenuActivity.btnNames.keySet()) return key;
        } catch (Throwable t) {
            Log.e(TAG, "resolveFirstActivity failed", t);
        }
        return "recommend";
    }

    private void legacyStartup() {
        try {
            if (SharedPreferencesUtil.getString(SharedPreferencesUtil.access_key, "").isEmpty()
                    && SharedPreferencesUtil.getLong("mid", 0) != 0) {
                checkCookieRefresh();
            }
            CookiesApi.checkCookies();
            goHome();
        } catch (IOException e) {
            runOnUiThread(() -> {
                MsgUtil.err(e);
                interruptSplash();
                splashTextView.setText("网络错误");
                splashTextView.postDelayed(() -> {
                    startActivity(new Intent(SplashActivity.this, LocalListActivity.class));
                    finish();
                }, 300);
            });
        } catch (JSONException e) {
            runOnUiThread(() -> MsgUtil.err(e));
            goHome();
        }
    }

    private void checkCookieRefresh() throws IOException {
        try {
            JSONObject cookieInfo = CookieRefreshApi.cookieInfo();
            if (cookieInfo.optBoolean("refresh")) {
                Log.e("Cookies", "需要刷新");
                if (!Objects.equals(SharedPreferencesUtil.getString(SharedPreferencesUtil.refresh_token, ""), "")) {
                    String correspondPath = CookieRefreshApi.getCorrespondPath(cookieInfo.getLong("timestamp"));
                    Log.e("CorrespondPath", correspondPath);
                    String refreshCsrf = CookieRefreshApi.getRefreshCsrf(correspondPath);
                    Log.e("RefreshCsrf", refreshCsrf);
                    if (CookieRefreshApi.refreshCookie(refreshCsrf)) {
                        MsgUtil.showMsg("Cookies已刷新");
                    } else {
                        MsgUtil.showMsgLong("登录信息过期，请重新登录！");
                        resetLogin();
                    }
                }
            }
        } catch (JSONException e) {
            MsgUtil.showMsgLong("登录信息过期，请重新登录！");
            resetLogin();
        }
    }

    private void resetLogin() {
        SharedPreferencesUtil.putLong(SharedPreferencesUtil.mid, 0L);
        SharedPreferencesUtil.putString(SharedPreferencesUtil.csrf, "");
        SharedPreferencesUtil.putString(SharedPreferencesUtil.cookies, "");
        SharedPreferencesUtil.putString(SharedPreferencesUtil.refresh_token, "");
        NetWorkUtil.refreshHeaders();
    }

    @SuppressLint("SetTextI18n")
    private void showSplashText(int i) {
        if (i > splashText.length()) splashTextView.setText(splashText);
        else splashTextView.setText(splashText.substring(0, i) + "_");
    }

    private void interruptSplash() {
        if (splashTimer != null) splashTimer.cancel();
        splashTimer = null;
        runOnUiThread(() -> splashTextView.setText(splashText));
    }

    @Override
    protected void onDestroy() {
        if (splashTimer != null) {
            splashTimer.cancel();
            splashTimer = null;
        }
        super.onDestroy();
    }
}

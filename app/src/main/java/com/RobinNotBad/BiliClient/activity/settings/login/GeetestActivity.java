package com.RobinNotBad.BiliClient.activity.settings.login;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.RobinNotBad.BiliClient.R;

/**
 * wjbili 0.6.0：极验（Geetest）人机验证 WebView。
 *
 * <p>密码登录返回 {@code code=-105}（需要验证码）时，{@code data.url} 里带有 gee_gt / gee_challenge /
 * recaptcha_token；本页把 {@code assets/geetest-validator/index.html}（直接取自 bilimiao2 foss 版，
 * GPL-3.0）加载进 WebView，用户拖动滑块完成后通过 JsBridge 把
 * challenge / validate / seccode 回传给 {@link SpecialLoginActivity}，再带着这组参数重试登录。
 */
public class GeetestActivity extends AppCompatActivity {

    public static final String EXTRA_GT = "gt";
    public static final String EXTRA_CHALLENGE = "challenge";
    public static final String EXTRA_RECAPTCHA_TOKEN = "recaptcha_token";

    public static final String RESULT_CHALLENGE = "out_challenge";
    public static final String RESULT_VALIDATE = "validate";
    public static final String RESULT_SECCODE = "seccode";

    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String gt = safe(getIntent().getStringExtra(EXTRA_GT));
        String challenge = safe(getIntent().getStringExtra(EXTRA_CHALLENGE));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));

        TextView bar = new TextView(this);
        bar.setText("‹  人机验证");
        bar.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        bar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bar.setTypeface(Typeface.DEFAULT_BOLD);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), 0, dp(12), 0);
        bar.setOnClickListener(v -> finish());
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        webView.setBackgroundColor(Color.parseColor("#0E1015"));
        webView.addJavascriptInterface(new JsBridge(), "JsBridge");
        root.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        if (gt.isEmpty() || challenge.isEmpty()) {
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        webView.loadUrl("file:///android_asset/geetest-validator/index.html?gt="
                + Uri.encode(gt) + "&challenge=" + Uri.encode(challenge));
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.removeJavascriptInterface("JsBridge");
            webView.destroy();
        }
        super.onDestroy();
    }

    private class JsBridge {
        @JavascriptInterface
        public void postMessage(String challenge, String validate, String seccode) {
            final Intent data = new Intent();
            data.putExtra(RESULT_CHALLENGE, safe(challenge));
            data.putExtra(RESULT_VALIDATE, safe(validate));
            data.putExtra(RESULT_SECCODE, safe(seccode));
            runOnUiThread(() -> {
                setResult(RESULT_OK, data);
                finish();
            });
        }

        @JavascriptInterface
        public void close() {
            runOnUiThread(() -> {
                setResult(RESULT_CANCELED);
                finish();
            });
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
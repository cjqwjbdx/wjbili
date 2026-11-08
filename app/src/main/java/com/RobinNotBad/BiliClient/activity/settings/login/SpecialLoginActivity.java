package com.RobinNotBad.BiliClient.activity.settings.login;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.SplashActivity;
import com.RobinNotBad.BiliClient.activity.base.BaseActivity;
import com.RobinNotBad.BiliClient.api.LoginApi;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.google.android.material.card.MaterialCardView;

import org.json.JSONObject;

/**
 * bilimiao 同款账号登录页：密码登录 / 短信验证码登录。
 *
 * <p>对齐 {@code apis/AuthApi.kt} 的 oauth2Login 与 smsLogin 两条链路，
 * 与二维码登录共用同一个 android_hd appkey，登录结果统一由
 * {@code BiliAuth.saveLoginInfo()} 落盘。
 *
 * <p>原版的「导入 web Cookie / 导出登录信息」页面已移除——那是 web 身份体系，
 * 与手机客户端 access_key 身份不兼容。
 */
public class SpecialLoginActivity extends BaseActivity {

    private EditText accountInput;
    private EditText secretInput;
    private TextView switchModeText;
    private MaterialCardView sendCode;
    private boolean smsMode = false;
    private boolean busy = false;
    private String captchaKey = "";

    @SuppressLint({"MissingInflatedId", "SetTextI18n"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_login);
        setPageName("账号登录");

        accountInput = findViewById(R.id.accountInput);
        secretInput = findViewById(R.id.secretInput);
        switchModeText = findViewById(R.id.switchModeText);
        sendCode = findViewById(R.id.sendCode);
        MaterialCardView switchMode = findViewById(R.id.switchMode);
        MaterialCardView confirm = findViewById(R.id.confirm);
        MaterialCardView refuse = findViewById(R.id.refuse);

        switchMode.setOnClickListener(v -> {
            smsMode = !smsMode;
            captchaKey = "";
            secretInput.setText("");
            accountInput.setText("");
            if (smsMode) {
                accountInput.setHint("手机号");
                secretInput.setHint("验证码");
                secretInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                sendCode.setVisibility(android.view.View.VISIBLE);
                switchModeText.setText("切换到密码登录");
            } else {
                accountInput.setHint("账号 / 手机号");
                secretInput.setHint("密码");
                secretInput.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
                sendCode.setVisibility(android.view.View.GONE);
                switchModeText.setText("切换到短信登录");
            }
        });

        sendCode.setOnClickListener(v -> {
            String tel = accountInput.getText().toString().trim();
            if (tel.isEmpty()) {
                MsgUtil.showMsg("请先填写手机号");
                return;
            }
            runAsync(() -> {
                JSONObject r = LoginApi.sendSmsCode("86", tel);
                captchaKey = r.optString("captcha_key", "");
                return r;
            }, "发送验证码");
        });

        confirm.setOnClickListener(v -> {
            String account = accountInput.getText().toString().trim();
            String secret = secretInput.getText().toString().trim();
            if (account.isEmpty() || secret.isEmpty()) {
                MsgUtil.showMsg("请填写完整");
                return;
            }
            if (smsMode && captchaKey.isEmpty()) {
                MsgUtil.showMsg("请先获取验证码");
                return;
            }
            runAsync(() -> smsMode
                    ? LoginApi.loginBySms("86", account, secret, captchaKey)
                    : LoginApi.loginByPassword(account, secret), "登录");
        });

        refuse.setOnClickListener(v -> finish());
    }

    private void runAsync(Call task, String tag) {
        if (busy) {
            return;
        }
        busy = true;
        MsgUtil.showMsg(tag + "中……");
        CenterThreadPool.run(() -> {
            JSONObject result = null;
            String error = null;
            try {
                result = task.call();
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final JSONObject r = result;
            final String err = error;
            runOnUiThread(() -> {
                busy = false;
                if (err != null) {
                    MsgUtil.showMsg(tag + "失败：" + err);
                    return;
                }
                if (r == null) {
                    MsgUtil.showMsg(tag + "失败：无响应");
                    return;
                }
                MsgUtil.showMsg(r.optString("msg", tag + "完成"));
                if (r.optBoolean("ok", false)) {
                    startActivity(new Intent(SpecialLoginActivity.this, SplashActivity.class));
                    finish();
                }
            });
        });
    }

    private interface Call {
        JSONObject call() throws Exception;
    }
}

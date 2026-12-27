package com.RobinNotBad.BiliClient.activity.settings.login;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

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
 * <p>0.6.e / 0.6.f「UI/UX 升级」：
 * <ul>
 *   <li>常驻字段标签 + 字段级错误提示（贴近字段、可被读屏播报），不再只弹 Toast；</li>
 *   <li>密码可见性切换（48dp 眼睛按钮），短信验证码 60 秒倒计时；</li>
 *   <li>提交时按钮内 loading 文案（登录中… / 发送中…）并防止重复点击；</li>
 *   <li>密码登录返回 {@code code=-105}（需要人机验证）时，自动拉起 {@link GeetestActivity}
 *       完成极验滑块，把 challenge / validate / seccode + recaptcha_token 带回后重试登录一次。</li>
 * </ul>
 */
public class SpecialLoginActivity extends BaseActivity {

    private static final int SMS_COOLDOWN_MS = 60_000;

    private EditText accountInput;
    private EditText secretInput;
    private TextView accountLabel;
    private TextView secretLabel;
    private TextView accountError;
    private TextView secretError;
    private TextView formError;
    private TextView switchModeText;
    private TextView sendCodeText;
    private TextView confirmText;
    private ImageButton toggleSecret;
    private MaterialCardView switchMode;
    private MaterialCardView sendCode;
    private MaterialCardView confirm;
    private MaterialCardView refuse;

    private boolean smsMode = false;
    private boolean busy = false;
    private boolean secretVisible = false;
    private long cooldownEnd = 0L;
    private CountDownTimer smsTimer;

    private String captchaKey = "";
    /** -105 响应里拿到的 recaptcha_token，验证完成后原样回传 */
    private String recaptchaToken = "";

    private final ActivityResultLauncher<Intent> geetestLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) {
                    showFormError("已取消人机验证，可重试或改用短信验证码登录");
                    return;
                }
                Intent data = result.getData();
                try {
                    JSONObject captcha = new JSONObject();
                    captcha.put("gee_challenge", data.getStringExtra(GeetestActivity.RESULT_CHALLENGE));
                    captcha.put("gee_validate", data.getStringExtra(GeetestActivity.RESULT_VALIDATE));
                    captcha.put("gee_seccode", data.getStringExtra(GeetestActivity.RESULT_SECCODE));
                    captcha.put("recaptcha_token", recaptchaToken == null ? "" : recaptchaToken);
                    String account = accountInput.getText().toString().trim();
                    String secret = secretInput.getText().toString().trim();
                    doPasswordLogin(account, secret, captcha);
                } catch (Exception e) {
                    showFormError("验证结果处理失败：" + e);
                }
            });

    @SuppressLint({"MissingInflatedId", "SetTextI18n"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_login);
        setPageName("账号登录");

        accountInput = findViewById(R.id.accountInput);
        secretInput = findViewById(R.id.secretInput);
        accountLabel = findViewById(R.id.accountLabel);
        secretLabel = findViewById(R.id.secretLabel);
        accountError = findViewById(R.id.accountError);
        secretError = findViewById(R.id.secretError);
        formError = findViewById(R.id.formError);
        switchModeText = findViewById(R.id.switchModeText);
        sendCodeText = findViewById(R.id.sendCodeText);
        confirmText = findViewById(R.id.confirmText);
        toggleSecret = findViewById(R.id.toggleSecret);
        switchMode = findViewById(R.id.switchMode);
        sendCode = findViewById(R.id.sendCode);
        confirm = findViewById(R.id.confirm);
        refuse = findViewById(R.id.refuse);

        toggleSecret.setOnClickListener(v -> {
            if (busy || smsMode) return;
            applySecretVisibility(!secretVisible);
        });

        switchMode.setOnClickListener(v -> {
            if (busy) return;
            applyMode(!smsMode);
        });

        sendCode.setOnClickListener(v -> onSendCodeClicked());

        confirm.setOnClickListener(v -> onConfirmClicked());

        refuse.setOnClickListener(v -> finish());

        accountInput.addTextChangedListener(new SimpleWatcher(() -> {
            hideFieldError(accountError);
            hideFieldError(formError);
        }));
        secretInput.addTextChangedListener(new SimpleWatcher(() -> {
            hideFieldError(secretError);
            hideFieldError(formError);
        }));

        secretInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_DONE || isEnter) {
                onConfirmClicked();
                return true;
            }
            return false;
        });

        applyMode(false);
    }

    @Override
    protected void onDestroy() {
        if (smsTimer != null) {
            smsTimer.cancel();
            smsTimer = null;
        }
        super.onDestroy();
    }

    // ===================== 登录方式切换 =====================

    private void applyMode(boolean sms) {
        smsMode = sms;
        captchaKey = "";
        secretVisible = false;
        clearErrors();
        accountInput.setText("");
        secretInput.setText("");

        if (smsMode) {
            accountLabel.setText("手机号");
            accountInput.setHint("11 位手机号");
            accountInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            secretLabel.setText("验证码");
            secretInput.setHint("6 位短信验证码");
            secretInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            secretInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
            toggleSecret.setVisibility(View.GONE);
            sendCode.setVisibility(View.VISIBLE);
            switchModeText.setText("使用账号密码登录");
            if (cooldownEnd > System.currentTimeMillis()) {
                long left = cooldownEnd - System.currentTimeMillis();
                sendCodeText.setText("重新获取（" + ((left + 999) / 1000) + "s）");
            } else {
                sendCodeText.setText("获取验证码");
            }
            updateSendCodeState();
        } else {
            accountLabel.setText("账号");
            accountInput.setHint("B 站账号 / 手机号");
            accountInput.setInputType(InputType.TYPE_CLASS_TEXT);
            secretLabel.setText("密码");
            secretInput.setHint("请输入密码");
            applySecretVisibility(false);
            toggleSecret.setVisibility(View.VISIBLE);
            sendCode.setVisibility(View.GONE);
            switchModeText.setText("使用短信验证码登录");
        }
        applySecretPadding();
    }

    private void applySecretVisibility(boolean visible) {
        secretVisible = visible;
        int selection = secretInput.getSelectionEnd();
        secretInput.setInputType(InputType.TYPE_CLASS_TEXT
                | (visible ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        int length = secretInput.getText() == null ? 0 : secretInput.getText().length();
        if (selection >= 0) {
            secretInput.setSelection(Math.min(selection, length));
        }
        toggleSecret.setImageResource(visible ? R.drawable.icon_eye_off : R.drawable.icon_eye);
        toggleSecret.setContentDescription(visible ? "隐藏密码" : "显示密码");
        applySecretPadding();
    }

    /** 密码可见时给右侧眼睛按钮留出位置；短信模式下恢复普通内边距 */
    private void applySecretPadding() {
        int start = secretInput.getPaddingStart();
        int top = secretInput.getPaddingTop();
        int bottom = secretInput.getPaddingBottom();
        int end = dp(smsMode || !secretVisible ? 14 : 52);
        secretInput.setPaddingRelative(start, top, end, bottom);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ===================== 发送验证码 =====================

    private void onSendCodeClicked() {
        if (busy) return;
        if (cooldownEnd > System.currentTimeMillis()) return;
        final String tel = accountInput.getText().toString().trim();
        if (tel.isEmpty()) {
            showFieldError(accountError, "请先填写手机号");
            accountInput.requestFocus();
            return;
        }
        if (!tel.matches("1\\d{10}")) {
            showFieldError(accountError, "手机号格式不对，应为 11 位数字");
            accountInput.requestFocus();
            return;
        }
        hideFieldError(accountError);
        hideFieldError(formError);

        runAsync(() -> {
            JSONObject r = LoginApi.sendSmsCode("86", tel);
            captchaKey = r.optString("captcha_key", "");
            return r;
        }, "发送验证码", "发送中…", false, this::handleSendCodeResult);
    }

    private void handleSendCodeResult(JSONObject r) {
        if (r == null) {
            resetSendCodeText();
            showFormError("验证码发送失败：没有收到响应，请稍后重试");
            return;
        }
        if (r.optBoolean("ok", false)) {
            MsgUtil.showMsg(r.optString("msg", "验证码已发送"));
            startSmsCountdown();
            secretInput.requestFocus();
        } else {
            resetSendCodeText();
            showFormError(r.optString("msg", "验证码发送失败，请稍后重试"));
        }
    }

    private void resetSendCodeText() {
        if (cooldownEnd <= System.currentTimeMillis()) {
            sendCodeText.setText("获取验证码");
        }
        updateSendCodeState();
    }

    private void startSmsCountdown() {
        cooldownEnd = System.currentTimeMillis() + SMS_COOLDOWN_MS;
        if (smsTimer != null) smsTimer.cancel();
        smsTimer = new CountDownTimer(SMS_COOLDOWN_MS, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                int seconds = (int) ((millisUntilFinished + 999) / 1000);
                sendCodeText.setText("重新获取（" + seconds + "s）");
                updateSendCodeState();
            }

            @Override
            public void onFinish() {
                cooldownEnd = 0L;
                sendCodeText.setText("重新获取验证码");
                updateSendCodeState();
            }
        }.start();
        updateSendCodeState();
    }

    private void updateSendCodeState() {
        boolean cooling = cooldownEnd > System.currentTimeMillis();
        boolean enabled = !busy && !cooling;
        sendCode.setEnabled(enabled);
        sendCode.setClickable(enabled);
        sendCode.setAlpha(enabled ? 1f : 0.6f);
        sendCodeText.setTextColor(ContextCompat.getColor(this, enabled ? R.color.pink : R.color.text_tertiary));
    }

    // ===================== 提交登录 =====================

    private void onConfirmClicked() {
        if (busy) return;
        String account = accountInput.getText().toString().trim();
        String secret = secretInput.getText().toString().trim();
        clearErrors();

        if (account.isEmpty()) {
            showFieldError(accountError, smsMode ? "请输入手机号" : "请输入账号");
            accountInput.requestFocus();
            return;
        }
        if (smsMode && !account.matches("1\\d{10}")) {
            showFieldError(accountError, "手机号格式不对，应为 11 位数字");
            accountInput.requestFocus();
            return;
        }
        if (secret.isEmpty()) {
            showFieldError(secretError, smsMode ? "请输入短信验证码" : "请输入密码");
            secretInput.requestFocus();
            return;
        }
        if (smsMode) {
            if (captchaKey.isEmpty()) {
                showFieldError(secretError, "请先点击「获取验证码」");
                sendCode.requestFocus();
                return;
            }
            runAsync(() -> LoginApi.loginBySms("86", account, secret, captchaKey),
                    "登录", "登录中…", true, this::handleLoginResult);
        } else {
            doPasswordLogin(account, secret, null);
        }
    }

    private void doPasswordLogin(String account, String secret, JSONObject captcha) {
        runAsync(() -> LoginApi.loginByPassword(account, secret, captcha), "登录", "登录中…", true, r -> {
            if (r != null && r.optBoolean("need_captcha", false)) {
                String gt = r.optString("gt", "");
                String challenge = r.optString("challenge", "");
                recaptchaToken = r.optString("recaptcha_token", "");
                if (gt.isEmpty() || challenge.isEmpty()) {
                    showFormError("登录需要人机验证，但未拿到验证参数，请改用二维码或短信登录");
                    return;
                }
                MsgUtil.showMsg("请完成滑块验证");
                Intent intent = new Intent(SpecialLoginActivity.this, GeetestActivity.class);
                intent.putExtra(GeetestActivity.EXTRA_GT, gt);
                intent.putExtra(GeetestActivity.EXTRA_CHALLENGE, challenge);
                intent.putExtra(GeetestActivity.EXTRA_RECAPTCHA_TOKEN, recaptchaToken);
                geetestLauncher.launch(intent);
                return;
            }
            handleLoginResult(r);
        });
    }

    private void handleLoginResult(JSONObject r) {
        if (r == null) {
            showFormError("登录失败：没有收到响应，请稍后重试");
            return;
        }
        String msg = r.optString("msg", "");
        if (r.optBoolean("ok", false)) {
            hideFieldError(formError);
            MsgUtil.showMsg(msg.isEmpty() ? "登录成功" : msg);
            startActivity(new Intent(SpecialLoginActivity.this, SplashActivity.class));
            finish();
        } else {
            showFormError(msg.isEmpty() ? "登录失败，请稍后重试" : msg);
        }
    }

    private void runAsync(Call task, String tag, String loadingText, boolean loginAction, ResultHandler handler) {
        if (busy) return;
        busy = true;
        switchMode.setClickable(false);
        switchMode.setEnabled(false);
        if (loginAction) {
            setConfirmLoading(true, loadingText);
        } else {
            sendCode.setEnabled(false);
            sendCode.setClickable(false);
            sendCode.setAlpha(0.6f);
            sendCodeText.setText(loadingText);
            sendCodeText.setTextColor(ContextCompat.getColor(this, R.color.text_tertiary));
        }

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
                switchMode.setEnabled(true);
                switchMode.setClickable(true);
                if (loginAction) {
                    setConfirmLoading(false, null);
                }
                if (err != null) {
                    if (!loginAction) resetSendCodeText();
                    showFormError(tag + "失败：" + err);
                    return;
                }
                handler.onResult(r);
            });
        });
    }

    private void setConfirmLoading(boolean loading, String text) {
        confirm.setEnabled(!loading);
        confirm.setClickable(!loading);
        confirm.setAlpha(loading ? 0.72f : 1f);
        confirmText.setText(loading ? text : "登录");
        if (!loading && smsMode) {
            updateSendCodeState();
        }
    }

    // ===================== 错误提示 =====================

    private void clearErrors() {
        hideFieldError(accountError);
        hideFieldError(secretError);
        hideFieldError(formError);
    }

    private void showFieldError(TextView target, String message) {
        target.setText(message);
        target.setVisibility(View.VISIBLE);
        target.announceForAccessibility(message);
    }

    private void hideFieldError(TextView target) {
        if (target.getVisibility() != View.GONE) {
            target.setVisibility(View.GONE);
        }
    }

    private void showFormError(String message) {
        showFieldError(formError, message);
    }

    private static class SimpleWatcher implements TextWatcher {
        private final Runnable onChanged;

        SimpleWatcher(Runnable onChanged) {
            this.onChanged = onChanged;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            onChanged.run();
        }
    }

    private interface Call {
        JSONObject call() throws Exception;
    }

    private interface ResultHandler {
        void onResult(JSONObject r);
    }
}
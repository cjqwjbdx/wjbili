package com.RobinNotBad.BiliClient.activity.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.RobinNotBad.BiliClient.BiliTerminal;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.api.HistoryApi;
import com.RobinNotBad.BiliClient.api.PlayerApi;
import com.RobinNotBad.BiliClient.model.PlayerData;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.Logu;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 最轻量版（0.6.e）自带轻量播放器。
 * 只使用 Android 系统自带的 MediaPlayer + SurfaceView，不打包 ijkplayer 等原生库，
 * 支持在线 MP4、本地视频、纯音频、进度记忆、历史进度上报、旋转（竖屏/横屏/自动旋转）、
 * 10 秒快进/快退与 0.5x~2.0x 倍速切换（Android 6.0+）。
 */
public class LitePlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final int STATE_IDLE = 0;
    private static final int STATE_PREPARING = 1;
    private static final int STATE_PREPARED = 2;
    private static final int STATE_PLAYING = 3;
    private static final int STATE_PAUSED = 4;
    private static final int STATE_ERROR = 5;

    private static final int CONTROLS_TIMEOUT_MS = 3500;
    private static final int SEEK_STEP_MS = 10000;
    private static final int PREPARE_TIMEOUT_MS = 15000;
    private static final int ORIENT_PORTRAIT = 0;
    private static final int ORIENT_LANDSCAPE = 1;
    private static final int ORIENT_SENSOR = 2;
    private static final float[] SPEED_OPTIONS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final String PREF_PLAYBACK_SPEED = "lite_playback_speed";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private FrameLayout root, controls;
    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private ProgressBar loading;
    private ImageButton btnBack, btnPlay, btnCenterPlay, btnRotate;
    private TextView tvTitle, tvTime, tvDuration, tvError, tvAudioTitle, tvAudioStatus, tvSpeed, btnRewind, btnForward, btnRetry, btnExit;
    private LinearLayout audioPanel, errorPanel;
    private SeekBar seekBar;

    private PlayerData playerData;
    private String videoUrl;
    private String title;
    private boolean isLocal;
    private boolean isAudioOnly;
    private boolean surfaceReady;
    private boolean destroyed;
    private boolean finishRequested;
    private int orientationMode = ORIENT_PORTRAIT;
    private float playbackSpeed = 1.0f;
    private boolean controlsVisible = true;
    private boolean userSeeking;
    private boolean isPlaying;
    private boolean startPausedOnPrepare;
    private boolean progressReported;
    private boolean loopEnabled;

    private int state = STATE_IDLE;
    private int videoWidth, videoHeight;
    private int durationMs;
    private int resumePositionMs;
    private int lastKnownPositionMs;

    private MediaPlayer player;

    private final Runnable hideControlsRunnable = new Runnable() {
        @Override
        public void run() {
            hideControls();
        }
    };

    private final Runnable prepareTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (destroyed || finishRequested || state != STATE_PREPARING) return;
            showError("加载超时，请检查网络后重试");
        }
    };

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            updateProgress();
            if (player != null && (state == STATE_PLAYING || state == STATE_PREPARED)) {
                handler.postDelayed(this, 500);
            }
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(BiliTerminal.getFitDisplayContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        orientationMode = (SharedPreferencesUtil.getBoolean("player_autolandscape", false)
                || SharedPreferencesUtil.getBoolean("ui_landscape", false))
                ? ORIENT_LANDSCAPE : ORIENT_PORTRAIT;
        if (orientationMode == ORIENT_LANDSCAPE
                && SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false)) {
            orientationMode = ORIENT_PORTRAIT;
        }
        applyOrientationMode();

        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        applyImmersive();

        setContentView(R.layout.activity_lite_player);
        bindViews();

        if (!readIntent()) {
            finish();
            return;
        }

        loopEnabled = SharedPreferencesUtil.getBoolean("player_loop", false);
        playbackSpeed = SharedPreferencesUtil.getFloat(PREF_PLAYBACK_SPEED, 1.0f);
        if (!isSupportedSpeed(playbackSpeed)) playbackSpeed = 1.0f;
        setupUi();
        setupSurface();

        if (isAudioOnly) {
            startPrepare();
        }
    }

    private void applyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    private void bindViews() {
        root = findViewById(R.id.lite_root);
        controls = findViewById(R.id.lite_controls);
        surfaceView = findViewById(R.id.lite_surface);
        loading = findViewById(R.id.lite_loading);
        btnBack = findViewById(R.id.lite_btn_back);
        btnPlay = findViewById(R.id.lite_btn_play);
        btnCenterPlay = findViewById(R.id.lite_center_play);
        btnRotate = findViewById(R.id.lite_btn_rotate);
        tvSpeed = findViewById(R.id.lite_btn_speed);
        btnRewind = findViewById(R.id.lite_btn_rewind);
        btnForward = findViewById(R.id.lite_btn_forward);
        btnRetry = findViewById(R.id.lite_btn_retry);
        btnExit = findViewById(R.id.lite_btn_exit);
        tvTitle = findViewById(R.id.lite_title);
        tvTime = findViewById(R.id.lite_time);
        tvDuration = findViewById(R.id.lite_duration);
        tvError = findViewById(R.id.lite_error_text);
        tvAudioTitle = findViewById(R.id.lite_audio_title);
        tvAudioStatus = findViewById(R.id.lite_audio_status);
        audioPanel = findViewById(R.id.lite_audio_panel);
        errorPanel = findViewById(R.id.lite_error_panel);
        seekBar = findViewById(R.id.lite_seek);

        btnBack.setOnClickListener(v -> finish());
        controls.setOnClickListener(v -> toggleControls());
        surfaceView.setOnClickListener(v -> toggleControls());
        audioPanel.setOnClickListener(v -> toggleControls());
        btnPlay.setOnClickListener(v -> togglePlay());
        btnCenterPlay.setOnClickListener(v -> togglePlay());
        btnRotate.setOnClickListener(v -> toggleOrientation());
        tvSpeed.setOnClickListener(v -> cyclePlaybackSpeed());
        tvSpeed.setOnLongClickListener(v -> {
            changePlaybackSpeed(1.0f, true);
            return true;
        });
        btnRewind.setOnClickListener(v -> seekBy(-SEEK_STEP_MS));
        btnForward.setOnClickListener(v -> seekBy(SEEK_STEP_MS));
        btnRetry.setOnClickListener(v -> retryPlayback());
        btnExit.setOnClickListener(v -> finish());

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) tvTime.setText(formatTime(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                userSeeking = true;
                handler.removeCallbacks(hideControlsRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                if (player != null && (state == STATE_PLAYING || state == STATE_PAUSED || state == STATE_PREPARED)) {
                    int target = Math.max(0, Math.min(sb.getProgress(), Math.max(durationMs, 1)));
                    try {
                        player.seekTo(target);
                    } catch (Exception ignored) {
                    }
                    lastKnownPositionMs = target;
                    resumePositionMs = target;
                }
                if (isPlaying) scheduleHideControls();
            }
        });

        root.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                resizeSurface();
            }
        });
    }

    private boolean readIntent() {
        Intent intent = getIntent();
        if (intent == null) return false;
        playerData = (PlayerData) intent.getParcelableExtra("data");
        if (playerData == null) return false;
        videoUrl = playerData.videoUrl == null ? "" : playerData.videoUrl;
        title = playerData.title == null ? "" : playerData.title;
        if (videoUrl.isEmpty()) return false;

        String lower = videoUrl.toLowerCase(Locale.ROOT);
        isLocal = playerData.isLocal() || lower.startsWith("/") || lower.startsWith("file://")
                || lower.startsWith("content://");
        isAudioOnly = intent.getBooleanExtra("audio_only", false)
                || (isLocal && lower.endsWith(".m4a"))
                || (!isLocal && SharedPreferencesUtil.getBoolean("player_audio_only", false));
        return true;
    }

    private void setupUi() {
        tvTitle.setText(title);
        if (isAudioOnly) {
            surfaceView.setVisibility(View.GONE);
            audioPanel.setVisibility(View.VISIBLE);
            tvAudioTitle.setText(title);
        } else {
            audioPanel.setVisibility(View.GONE);
            surfaceView.setVisibility(View.VISIBLE);
        }
        showControls();
        updatePlayButtons();
    }

    private void setupSurface() {
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (isAudioOnly || destroyed || state == STATE_ERROR) return;
        if (player == null) {
            startPrepare();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        videoSurfacePostResize();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        if (isAudioOnly || destroyed) return;
        if (state == STATE_ERROR) return;
        startPausedOnPrepare = (state == STATE_PAUSED);
        rememberPosition();
        releasePlayer();
        loading.setVisibility(View.GONE);
        updatePlayButtons();
    }

    private void startPrepare() {
        if (destroyed || finishRequested) return;
        if (!isAudioOnly && !surfaceReady) return;
        if (videoUrl == null || videoUrl.isEmpty()) {
            showError("未获取到视频地址");
            return;
        }

        releasePlayer();
        errorPanel.setVisibility(View.GONE);
        state = STATE_PREPARING;
        isPlaying = false;
        durationMs = 0;
        lastKnownPositionMs = 0;
        videoWidth = 0;
        videoHeight = 0;
        seekBar.setMax(1);
        seekBar.setProgress(0);
        seekBar.setSecondaryProgress(0);
        tvTime.setText("00:00");
        tvDuration.setText("--:--");
        loading.setVisibility(View.VISIBLE);
        showControls();
        updatePlayButtons();
        updateKeepScreenOn();
        handler.removeCallbacks(prepareTimeoutRunnable);
        handler.postDelayed(prepareTimeoutRunnable, PREPARE_TIMEOUT_MS);

        try {
            MediaPlayer mp = new MediaPlayer();
            player = mp;
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setScreenOnWhilePlaying(true);
            mp.setOnPreparedListener(this::onPrepared);
            mp.setOnCompletionListener(this::onCompletion);
            mp.setOnErrorListener(this::onError);
            mp.setOnBufferingUpdateListener((m, percent) -> {
                if (durationMs > 0) {
                    seekBar.setSecondaryProgress((int) ((long) durationMs * percent / 100));
                }
            });
            mp.setOnInfoListener((m, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    if (state == STATE_PLAYING || state == STATE_PREPARED) {
                        loading.setVisibility(View.VISIBLE);
                    }
                } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END
                        || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    if (state != STATE_PREPARING) loading.setVisibility(View.GONE);
                }
                return false;
            });
            mp.setOnVideoSizeChangedListener((m, w, h) -> {
                videoWidth = w;
                videoHeight = h;
                resizeSurface();
            });
            mp.setOnSeekCompleteListener(m -> {
                if (state == STATE_PAUSED) updateProgressOnce();
            });

            if (!isAudioOnly) {
                mp.setSurface(surfaceHolder.getSurface());
            }

            if (isLocal) {
                if (videoUrl.startsWith("content://") || videoUrl.startsWith("file://")) {
                    mp.setDataSource(this, Uri.parse(videoUrl));
                } else {
                    mp.setDataSource(videoUrl);
                }
            } else {
                Map<String, String> headers = new HashMap<>();
                headers.put("Referer", "https://www.bilibili.com/");
                String cookie = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "");
                if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                headers.put("User-Agent", NetWorkUtil.USER_AGENT_WEB);
                mp.setDataSource(this, Uri.parse(videoUrl), headers);
            }
            mp.prepareAsync();
        } catch (Throwable e) {
            Logu.e("轻量播放器", "准备失败：" + e);
            showError("无法打开视频：" + e.getMessage());
        }
    }

    private void onPrepared(MediaPlayer mp) {
        if (mp != player || destroyed || finishRequested) return;
        handler.removeCallbacks(prepareTimeoutRunnable);

        state = STATE_PREPARED;
        durationMs = Math.max(mp.getDuration(), 0);
        seekBar.setMax(durationMs > 0 ? durationMs : 1);
        tvDuration.setText(durationMs > 0 ? formatTime(durationMs) : "--:--");
        videoWidth = mp.getVideoWidth();
        videoHeight = mp.getVideoHeight();
        resizeSurface();

        int startPos = resumePositionMs;
        boolean fromHistory = false;
        if (startPos <= 0 && !isLocal && SharedPreferencesUtil.getBoolean("player_from_last", true)) {
            int hist = playerData.progress;
            if (hist > 5) {
                startPos = hist;
                fromHistory = true;
            }
        }
        if (startPos > 0 && durationMs > 0 && startPos >= durationMs - 1000) {
            startPos = 0;
            fromHistory = false;
        }

        loading.setVisibility(View.GONE);
        resumePositionMs = 0;
        lastKnownPositionMs = startPos;
        seekBar.setProgress(startPos);
        tvTime.setText(formatTime(startPos));

        boolean autoStart = !startPausedOnPrepare;
        startPausedOnPrepare = false;

        if (autoStart) {
            if (startPos > 0) {
                try {
                    mp.seekTo(startPos);
                } catch (Exception ignored) {
                }
            }
            try {
                mp.start();
            } catch (Exception e) {
                showError("播放失败：" + e.getMessage());
                return;
            }
            state = STATE_PLAYING;
            isPlaying = true;
            applyPlaybackSpeedAfterStart();
            if (fromHistory && startPos > 0) {
                Toast.makeText(this, "已从上次的位置播放", Toast.LENGTH_SHORT).show();
            }
            updateProgressOnce();
            updatePlayButtons();
            updateKeepScreenOn();
            showControls();
            startProgressTicker();
            scheduleHideControls();
        } else {
            state = STATE_PAUSED;
            isPlaying = false;
            if (startPos > 0) {
                try {
                    mp.seekTo(startPos);
                } catch (Exception ignored) {
                }
            }
            updatePlayButtons();
            updateKeepScreenOn();
            showControls();
        }
    }

    private void onCompletion(MediaPlayer mp) {
        if (mp != player) return;
        handler.removeCallbacks(progressRunnable);
        if (loopEnabled) {
            try {
                mp.seekTo(0);
                mp.start();
            } catch (Exception ignored) {
            }
            state = STATE_PLAYING;
            isPlaying = true;
            lastKnownPositionMs = 0;
            updatePlayButtons();
            updateKeepScreenOn();
            startProgressTicker();
            scheduleHideControls();
            return;
        }
        state = STATE_PAUSED;
        isPlaying = false;
        lastKnownPositionMs = durationMs;
        if (durationMs > 0) {
            seekBar.setProgress(durationMs);
            tvTime.setText(formatTime(durationMs));
        }
        updatePlayButtons();
        updateKeepScreenOn();
        showControls();
        handler.removeCallbacks(hideControlsRunnable);
    }

    private boolean onError(MediaPlayer mp, int what, int extra) {
        if (mp != player) return true;
        Logu.e("轻量播放器", "播放错误 what=" + what + " extra=" + extra);
        showError("播放失败（错误码 " + what + " / " + extra + "）");
        return true;
    }

    private void showError(String message) {
        handler.removeCallbacks(progressRunnable);
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(prepareTimeoutRunnable);
        rememberPosition();
        releasePlayer();
        state = STATE_ERROR;
        loading.setVisibility(View.GONE);
        String shortMessage = message == null ? "" : message.trim();
        if (shortMessage.length() > 44) shortMessage = shortMessage.substring(0, 44) + "…";
        tvError.setText(shortMessage + "\n可点“重试”，或到 设置→播放器选择 换外置播放器");
        errorPanel.setVisibility(View.VISIBLE);
        showControls();
        updatePlayButtons();
        updateKeepScreenOn();
    }

    private void retryPlayback() {
        if (destroyed || finishRequested) return;
        errorPanel.setVisibility(View.GONE);
        boolean direct = (isLocal || (playerData != null && playerData.isLive()))
                && videoUrl != null && !videoUrl.trim().isEmpty();
        if (direct) {
            state = STATE_IDLE;
            startPrepare();
            return;
        }
        // 在线直链可能已过期，重试时重新取流；加载期间沿用 prepare 超时保护。
        state = STATE_PREPARING;
        isPlaying = false;
        durationMs = 0;
        loading.setVisibility(View.VISIBLE);
        showControls();
        updatePlayButtons();
        updateKeepScreenOn();
        handler.removeCallbacks(prepareTimeoutRunnable);
        handler.postDelayed(prepareTimeoutRunnable, PREPARE_TIMEOUT_MS);
        PlayerApi.refreshLiteUrl(playerData, (url, error) -> {
            if (destroyed || finishRequested || state != STATE_PREPARING) return;
            handler.removeCallbacks(prepareTimeoutRunnable);
            if (error != null || url == null || url.trim().isEmpty()) {
                showError("获取播放地址失败" + (error == null || error.isEmpty() ? "" : "：" + error));
                return;
            }
            videoUrl = url;
            state = STATE_IDLE;
            startPrepare();
        });
    }

    private void togglePlay() {
        if (destroyed || finishRequested) return;
        if (state == STATE_PREPARING) {
            showControls();
            return;
        }
        if (state == STATE_ERROR) {
            retryPlayback();
            return;
        }
        if (player == null) {
            if (state == STATE_IDLE) {
                startPausedOnPrepare = false;
                startPrepare();
            }
            return;
        }
        if (state == STATE_PLAYING) {
            try {
                player.pause();
            } catch (Exception ignored) {
            }
            state = STATE_PAUSED;
            isPlaying = false;
            rememberPosition();
            handler.removeCallbacks(progressRunnable);
            handler.removeCallbacks(hideControlsRunnable);
            updateProgressOnce();
            updatePlayButtons();
            updateKeepScreenOn();
            showControls();
        } else if (state == STATE_PAUSED || state == STATE_PREPARED) {
            try {
                player.start();
            } catch (Exception e) {
                showError("播放失败：" + e.getMessage());
                return;
            }
            state = STATE_PLAYING;
            isPlaying = true;
            applyPlaybackSpeedAfterStart();
            updatePlayButtons();
            updateKeepScreenOn();
            showControls();
            startProgressTicker();
            scheduleHideControls();
        }
    }

    private void seekBy(int deltaMs) {
        if (player == null || durationMs <= 0) return;
        if (!(state == STATE_PLAYING || state == STATE_PAUSED || state == STATE_PREPARED)) return;
        int current = lastKnownPositionMs;
        try {
            current = player.getCurrentPosition();
        } catch (Exception ignored) {
        }
        int target = Math.max(0, Math.min(durationMs, current + deltaMs));
        try {
            player.seekTo(target);
        } catch (Exception ignored) {
        }
        lastKnownPositionMs = target;
        resumePositionMs = target;
        seekBar.setProgress(target);
        tvTime.setText(formatTime(target));
        showControls();
        if (isPlaying) scheduleHideControls();
    }

    private void updateProgressOnce() {
        if (player == null || destroyed) return;
        int pos = lastKnownPositionMs;
        try {
            pos = player.getCurrentPosition();
            int d = player.getDuration();
            if (d > 0 && d != durationMs) {
                durationMs = d;
                seekBar.setMax(d);
                tvDuration.setText(formatTime(d));
            }
        } catch (Exception ignored) {
        }
        lastKnownPositionMs = pos;
        if (!userSeeking) {
            seekBar.setProgress(Math.max(0, Math.min(pos, seekBar.getMax())));
            tvTime.setText(formatTime(pos));
        }
    }

    private void updateProgress() {
        if (player == null || destroyed) return;
        if (state != STATE_PLAYING && state != STATE_PAUSED && state != STATE_PREPARED) return;
        updateProgressOnce();
    }

    private void startProgressTicker() {
        handler.removeCallbacks(progressRunnable);
        handler.postDelayed(progressRunnable, 300);
    }

    private void rememberPosition() {
        if (player != null && (state == STATE_PREPARED || state == STATE_PLAYING || state == STATE_PAUSED)) {
            try {
                int pos = player.getCurrentPosition();
                if (pos > 0) {
                    resumePositionMs = pos;
                    lastKnownPositionMs = pos;
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void releasePlayer() {
        handler.removeCallbacks(progressRunnable);
        handler.removeCallbacks(prepareTimeoutRunnable);
        if (player != null) {
            try {
                player.reset();
            } catch (Exception ignored) {
            }
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        state = STATE_IDLE;
        isPlaying = false;
        updateKeepScreenOn();
    }

    private void updateKeepScreenOn() {
        if (destroyed) return;
        boolean keep = state == STATE_PREPARING || state == STATE_PREPARED || state == STATE_PLAYING;
        if (keep) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void toggleOrientation() {
        // 竖屏 → 横屏 → 自动旋转 → 竖屏 三态循环，三种模式都能在小屏/非方屏设备上使用
        orientationMode = (orientationMode + 1) % 3;
        applyOrientationMode();
        updatePlayButtons();
        Toast.makeText(this, "屏幕方向：" + orientationModeLabel(), Toast.LENGTH_SHORT).show();
        showControls();
        scheduleHideControls();
    }

    private void applyOrientationMode() {
        try {
            if (orientationMode == ORIENT_LANDSCAPE) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            } else if (orientationMode == ORIENT_SENSOR) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
            } else {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            }
        } catch (Exception e) {
            Logu.e("轻量播放器", "切换屏幕方向失败：" + e);
        }
        videoSurfacePostResize();
    }

    private String orientationModeLabel() {
        if (orientationMode == ORIENT_LANDSCAPE) return "横屏";
        if (orientationMode == ORIENT_SENSOR) return "自动旋转";
        return "竖屏";
    }

    private boolean isSupportedSpeed(float speed) {
        for (float option : SPEED_OPTIONS) {
            if (Math.abs(option - speed) < 0.001f) return true;
        }
        return false;
    }

    private String formatSpeed(float speed) {
        int scaled = Math.round(speed * 100f);
        if (scaled % 100 == 0) return String.format(Locale.US, "%d.0x", scaled / 100);
        if (scaled % 10 == 0) return String.format(Locale.US, "%.1fx", scaled / 100f);
        return String.format(Locale.US, "%.2fx", scaled / 100f);
    }

    private void cyclePlaybackSpeed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            Toast.makeText(this, "当前系统不支持倍速（需 Android 6.0 及以上）", Toast.LENGTH_SHORT).show();
            return;
        }
        int current = 0;
        for (int i = 0; i < SPEED_OPTIONS.length; i++) {
            if (Math.abs(SPEED_OPTIONS[i] - playbackSpeed) < 0.001f) {
                current = i;
                break;
            }
        }
        float next = SPEED_OPTIONS[(current + 1) % SPEED_OPTIONS.length];
        changePlaybackSpeed(next, true);
    }

    private void changePlaybackSpeed(float target, boolean showToast) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            if (showToast) {
                Toast.makeText(this, "当前系统不支持倍速（需 Android 6.0 及以上）", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (!isSupportedSpeed(target)) return;
        if (Math.abs(target - playbackSpeed) < 0.001f) {
            if (showToast) {
                Toast.makeText(this, "当前倍速 " + formatSpeed(playbackSpeed), Toast.LENGTH_SHORT).show();
            }
            updatePlayButtons();
            return;
        }
        if (state == STATE_PLAYING && player != null) {
            if (!applyPlaybackSpeed(player, target)) {
                if (showToast) {
                    Toast.makeText(this, "当前设备不支持该倍速", Toast.LENGTH_SHORT).show();
                }
                return;
            }
        }
        playbackSpeed = target;
        SharedPreferencesUtil.putFloat(PREF_PLAYBACK_SPEED, target);
        updatePlayButtons();
        if (showToast) {
            Toast.makeText(this, "倍速 " + formatSpeed(target), Toast.LENGTH_SHORT).show();
        }
    }

    private boolean applyPlaybackSpeed(MediaPlayer mp, float speed) {
        if (mp == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                PlaybackParams params = mp.getPlaybackParams();
                params.setSpeed(speed);
                mp.setPlaybackParams(params);
                return true;
            } catch (Throwable e) {
                Logu.e("轻量播放器", "设置倍速失败：" + e);
                return false;
            }
        }
        return Math.abs(speed - 1.0f) < 0.001f;
    }

    private void applyPlaybackSpeedAfterStart() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || player == null) return;
        if (!applyPlaybackSpeed(player, playbackSpeed)
                && Math.abs(playbackSpeed - 1.0f) > 0.001f) {
            playbackSpeed = 1.0f;
            SharedPreferencesUtil.putFloat(PREF_PLAYBACK_SPEED, 1.0f);
            Toast.makeText(this, "当前设备不支持该倍速，已恢复 1.0x", Toast.LENGTH_SHORT).show();
            try {
                applyPlaybackSpeed(player, 1.0f);
            } catch (Throwable ignored) {
            }
            updatePlayButtons();
        }
    }

    private void videoSurfacePostResize() {
        if (surfaceView != null) {
            surfaceView.post(this::resizeSurface);
        }
    }

    private void resizeSurface() {
        if (isAudioOnly || surfaceView == null || videoWidth <= 0 || videoHeight <= 0) return;
        int containerW = root.getWidth();
        int containerH = root.getHeight();
        if (containerW <= 0 || containerH <= 0) return;

        float videoRatio = (float) videoWidth / (float) videoHeight;
        float containerRatio = (float) containerW / (float) containerH;
        int targetW, targetH;
        if (videoRatio > containerRatio) {
            targetW = containerW;
            targetH = Math.round(containerW / videoRatio);
        } else {
            targetH = containerH;
            targetW = Math.round(containerH * videoRatio);
        }
        targetW = Math.max(1, targetW);
        targetH = Math.max(1, targetH);

        if (surfaceView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
            if (lp.width != targetW || lp.height != targetH) {
                lp.width = targetW;
                lp.height = targetH;
                lp.gravity = Gravity.CENTER;
                surfaceView.setLayoutParams(lp);
            }
        }
    }

    private void showControls() {
        controlsVisible = true;
        if (controls != null) controls.setVisibility(View.VISIBLE);
        updatePlayButtons();
    }

    private void hideControls() {
        if (!isPlaying) return;
        controlsVisible = false;
        if (controls != null) controls.setVisibility(View.GONE);
        updatePlayButtons();
    }

    private void toggleControls() {
        if (controlsVisible) {
            hideControls();
        } else {
            showControls();
            if (isPlaying) scheduleHideControls();
        }
    }

    private void scheduleHideControls() {
        handler.removeCallbacks(hideControlsRunnable);
        if (isPlaying) handler.postDelayed(hideControlsRunnable, CONTROLS_TIMEOUT_MS);
    }

    private void updatePlayButtons() {
        if (btnPlay == null) return;
        btnPlay.setImageResource(isPlaying ? R.drawable.btn_player_pause : R.drawable.btn_player_play);
        btnPlay.setContentDescription(isPlaying ? "暂停" : "播放");
        boolean showCenterPlay = !isPlaying && controlsVisible
                && (state == STATE_PAUSED || state == STATE_PREPARED);
        btnCenterPlay.setVisibility(showCenterPlay ? View.VISIBLE : View.GONE);
        if (tvAudioStatus != null) {
            String status;
            if (state == STATE_PLAYING) {
                status = "音频播放中";
            } else if (state == STATE_PREPARING) {
                status = "加载中…";
            } else if (state == STATE_PAUSED || state == STATE_PREPARED) {
                status = "已暂停";
            } else {
                status = "音频播放";
            }
            tvAudioStatus.setText(status);
        }
        if (tvSpeed != null) {
            tvSpeed.setText(formatSpeed(playbackSpeed));
            boolean isDefaultSpeed = Math.abs(playbackSpeed - 1.0f) < 0.001f;
            tvSpeed.setTextColor(ContextCompat.getColor(this,
                    isDefaultSpeed ? R.color.text_secondary : R.color.pink));
            tvSpeed.setContentDescription("倍速 " + formatSpeed(playbackSpeed) + "，点击切换，长按恢复 1.0x");
        }
        if (btnRotate != null) {
            btnRotate.setContentDescription("旋转屏幕，当前" + orientationModeLabel());
        }
    }

    private String formatTime(int ms) {
        if (ms < 0) ms = 0;
        int totalSeconds = ms / 1000;
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    private void reportProgressOnce() {
        if (progressReported || isLocal || playerData == null) return;
        progressReported = true;
        int posMs = lastKnownPositionMs > 0 ? lastKnownPositionMs : resumePositionMs;
        if (posMs <= 0) return;
        final long aid = playerData.aid;
        final long cid = playerData.cid;
        final long mid = playerData.mid;
        if (aid <= 0 || cid <= 0 || mid == 0) return;
        final long seconds = posMs / 1000L;
        CenterThreadPool.run(() -> {
            try {
                HistoryApi.reportHistory(aid, cid, seconds);
            } catch (Exception e) {
                Logu.e("轻量播放器", "进度上报失败：" + e);
            }
        });
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        videoSurfacePostResize();
        applyImmersive();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null && state == STATE_PLAYING
                && !SharedPreferencesUtil.getBoolean("player_background", false)) {
            try {
                player.pause();
            } catch (Exception ignored) {
            }
            state = STATE_PAUSED;
            isPlaying = false;
            rememberPosition();
            handler.removeCallbacks(progressRunnable);
            handler.removeCallbacks(hideControlsRunnable);
            updatePlayButtons();
            updateKeepScreenOn();
            showControls();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        updateKeepScreenOn();
    }

    @Override
    public void onBackPressed() {
        if (SharedPreferencesUtil.getBoolean("back_disable", false)) return;
        finish();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_HEADSETHOOK) {
            togglePlay();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void finish() {
        if (!finishRequested) {
            finishRequested = true;
            rememberPosition();
            if (lastKnownPositionMs > 0) {
                Intent result = new Intent();
                result.putExtra("progress", lastKnownPositionMs);
                setResult(RESULT_OK, result);
            }
            reportProgressOnce();
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        super.finish();
    }

    @Override
    protected void onDestroy() {
        finishRequested = true;
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        rememberPosition();
        reportProgressOnce();
        releasePlayer();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onDestroy();
    }
}
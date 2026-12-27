package com.RobinNotBad.BiliClient.activity.settings;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity;
import com.RobinNotBad.BiliClient.api.AppInfoApi;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.switchmaterial.SwitchMaterial;

/**
 * 复杂版设置主页：在 main 版（0.5.0）基础上恢复 0.2.0 去掉的
 * 公告列表 / 检查更新 / 启动时检查更新 / 清除教程进度（布局里的卡片 0.2.0 起一直保留着）。
 */
public class SettingMainActivity extends InstanceActivity {

    private int eggClick = 0;

    private int refreshTutorialClick = 0;

    @SuppressLint({"MissingInflatedId", "InflateParams"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        asyncInflate(R.layout.activity_setting_main, ((layoutView, id) -> {
            Log.e("debug", "进入设置页");

            // bilimiao 登录入口：二维码 / 密码 / 短信，均为同一个 android_hd 身份
            MaterialCardView login_cookie = findViewById(R.id.login_cookie);
            login_cookie.setOnClickListener(view -> startActivity(new Intent(this, LoginActivity.class)));

            //登录
            MaterialCardView login = findViewById(R.id.login);
            if (SharedPreferencesUtil.getLong("mid", 0) == 0) {
                login_cookie.setVisibility(View.GONE);
                login.setVisibility(View.VISIBLE);
                login.setOnClickListener(view -> startActivity(new Intent(this, LoginActivity.class)));
            }

            //播放器选择
            MaterialCardView playerSetting = findViewById(R.id.playerSetting);
            playerSetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingPlayerChooseActivity.class);
                startActivity(intent);
            });


            //内置播放器设置
            MaterialCardView clientPlayerSetting = findViewById(R.id.terminalPlayerSetting);
            clientPlayerSetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingTerminalPlayerActivity.class);
                startActivity(intent);
            });

            //界面设置
            MaterialCardView uiSetting = findViewById(R.id.uiSetting);
            uiSetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingUIActivity.class);
                startActivity(intent);
            });

            // 菜单设置
            MaterialCardView menuSetting = findViewById(R.id.menuSetting);
            menuSetting.setOnClickListener(view -> startActivity(new Intent(this, SettingMenuActivity.class)));

            //偏好设置
            MaterialCardView prefSetting = findViewById(R.id.prefSetting);
            prefSetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingPrefActivity.class);
                startActivity(intent);
            });

            //评论区设置
            MaterialCardView repliesSetting = findViewById(R.id.repliesSetting);
            repliesSetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingRepliesActivity.class);
                startActivity(intent);
            });

            //信息设置
            MaterialCardView infoSetting = findViewById(R.id.infoSetting);
            infoSetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingInfoActivity.class);
                startActivity(intent);
            });

            //实验性设置
            MaterialCardView laboratorySetting = findViewById(R.id.laboratory);
            //laboratorySetting.setVisibility(View.GONE);
            laboratorySetting.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, SettingLaboratoryActivity.class);
                startActivity(intent);
            });

            //关于
            MaterialCardView about = findViewById(R.id.about);
            about.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, AboutActivity.class);
                startActivity(intent);
            });

            //彩蛋
            String[] eggList = getResources().getStringArray(R.array.eggs);
            about.setOnLongClickListener(view -> {
                MsgUtil.showText("回声洞", eggList[eggClick]);
                if (eggClick < eggList.length - 1) eggClick++;
                return true;
            });

            //检查更新（复杂版恢复）
            MaterialCardView checkUpdate = findViewById(R.id.checkupdate);
            checkUpdate.setOnClickListener(view -> {
                MsgUtil.showMsg("正在获取...");
                CenterThreadPool.run(() -> {
                    try {
                        AppInfoApi.checkUpdate(this, true);
                    } catch (Exception e) {
                        runOnUiThread(() -> MsgUtil.showMsg("连接到哔哩终端接口时发生错误"));
                    }
                });
            });

            //启动时检查更新开关（复杂版恢复）
            MaterialCardView autoCheckUpdateCard = findViewById(R.id.auto_check_update);
            SwitchMaterial autoCheckUpdateSwitch = findViewById(R.id.auto_check_update_switch);
            boolean autoCheckUpdateEnabled = SharedPreferencesUtil.getBoolean(
                    SharedPreferencesUtil.AUTO_CHECK_UPDATE_ENABLE, true);
            autoCheckUpdateSwitch.setChecked(autoCheckUpdateEnabled);
            autoCheckUpdateSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                SharedPreferencesUtil.putBoolean(
                        SharedPreferencesUtil.AUTO_CHECK_UPDATE_ENABLE, isChecked);
                MsgUtil.showMsg(isChecked ? "已开启启动时检查更新" : "已关闭启动时检查更新");
            });

            //数据迁移
            MaterialCardView dataMigration = findViewById(R.id.data_migration);
            dataMigration.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, DataMigrationActivity.class);
                startActivity(intent);
            });

            //公告列表（复杂版恢复）
            MaterialCardView announcement = findViewById(R.id.announcement);
            announcement.setOnClickListener(view -> {
                Intent intent = new Intent();
                intent.setClass(this, AnnouncementsActivity.class);
                startActivity(intent);
            });

            //清除教程进度（复杂版恢复）
            MaterialCardView refreshTutorial = findViewById(R.id.refresh_tutorial);
            refreshTutorial.setOnClickListener(view -> {
                if (refreshTutorialClick++ > 0) {
                    refreshTutorialClick = 0;

                    for (int i = 0; i < getResources().getStringArray(R.array.tutorial_list).length; i++) {
                        SharedPreferencesUtil.removeValue("tutorial_ver_" + getResources().getStringArray(R.array.tutorial_list)[i]);
                    }

                    MsgUtil.showMsg("教程进度已清除");
                } else MsgUtil.showMsg("再点一次清除");
            });

            MaterialCardView test = findViewById(R.id.test);    //用于测试
            test.setVisibility(SharedPreferencesUtil.getBoolean("developer", false) ? View.VISIBLE : View.GONE);
            test.setOnClickListener(view -> {
                Intent intent = new Intent(this, TestActivity.class);
                startActivity(intent);
            });

            findViewById(R.id.scrollView).requestFocus();
        }));
    }
}
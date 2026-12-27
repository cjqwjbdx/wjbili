package com.RobinNotBad.BiliClient.activity.settings;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.BaseActivity;
import com.RobinNotBad.BiliClient.util.FlavorExtras;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;

public class SettingMenuActivity extends BaseActivity {

    private SwitchMaterial menu_popular, menu_live, menu_precious;

    @SuppressLint("InflateParams")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        asyncInflate(R.layout.activity_setting_menu, (layoutView, resId) -> {

            menu_popular = findViewById(R.id.menu_popular);
            menu_popular.setChecked(SharedPreferencesUtil.getBoolean("menu_popular", true));

            menu_live = findViewById(R.id.menu_live);
            menu_live.setChecked(SharedPreferencesUtil.getBoolean("menu_live", true));

            menu_precious = findViewById(R.id.menu_precious);
            // 复杂版默认展示「入站必刷」，简单版没有这个菜单项
            menu_precious.setChecked(SharedPreferencesUtil.getBoolean("menu_precious", FlavorExtras.COMPLEX));

            MaterialButton sort_btn = findViewById(R.id.sort);
            sort_btn.setOnClickListener(view -> {
                Intent intent = new Intent(SettingMenuActivity.this, SortSettingActivity.class);
                startActivity(intent);
            });
        });
    }

    private void save() {
        SharedPreferencesUtil.putBoolean("menu_popular", menu_popular.isChecked());
        SharedPreferencesUtil.putBoolean("menu_live", menu_live.isChecked());
        SharedPreferencesUtil.putBoolean("menu_precious", menu_precious.isChecked());
    }

    @Override
    protected void onDestroy() {
        save();
        super.onDestroy();
    }
}

package com.RobinNotBad.BiliClient.activity.user.info;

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

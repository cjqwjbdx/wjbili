package com.RobinNotBad.BiliClient.activity;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.api.LotteryApi;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.MsgUtil;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 抽奖信息（只读）查询页。
 *
 * <p>wjbili 新增功能：上游 BiliClient 与 bilimiao2 均没有抽奖入口。
 * 只查开奖时间 / 状态 / 参与人数 / 奖品数量，不做自动转发、关注或参与
 * （写操作既有账号风控，也与 512 MB 低内存目标无关）。
 *
 * <p>支持从动态详情页通过 {@code dynamic_id} extra 预填 ID。
 */
public class LotteryActivity extends InstanceActivity {

    private EditText idEdit;
    private TextView resultView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lottery);
        setMenuClick();

        idEdit = findViewById(R.id.lottery_id_edit);
        resultView = findViewById(R.id.lottery_result);

        findViewById(R.id.lottery_query_btn).setOnClickListener(view -> query());

        String preset = getIntent().getStringExtra("dynamic_id");
        if (preset != null && !preset.isEmpty()) {
            idEdit.setText(preset);
            query();
        }
    }

    private void query() {
        String dynamicId = idEdit.getText().toString().trim();
        if (dynamicId.isEmpty()) {
            MsgUtil.showMsg("请输入动态 ID");
            return;
        }
        // 稳定的加载反馈：结果区先给确定文案，不使用闪烁 spinner
        resultView.setText("正在查询抽奖信息…");
        CenterThreadPool.run(() -> {
            try {
                LotteryApi.LotteryInfo info = LotteryApi.getNotice(dynamicId);
                String text = info == null ? "该动态不是抽奖动态，或接口未返回抽奖信息。" : format(info);
                runOnUiThread(() -> resultView.setText(text));
            } catch (Throwable t) {
                String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                runOnUiThread(() -> resultView.setText("查询失败：" + msg));
            }
        });
    }

    private static String format(LotteryApi.LotteryInfo info) {
        StringBuilder sb = new StringBuilder();
        sb.append("抽奖 ID：").append(info.lotteryId).append('\n');
        sb.append("状态：").append(info.isFinished() ? "已开奖" : "未开奖").append('\n');
        if (info.lotteryTime > 0) {
            String time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
                    .format(new Date(info.lotteryTime * 1000L));
            sb.append("开奖时间：").append(time).append('\n');
        }
        sb.append("参与人数：").append(info.participants).append('\n');
        sb.append("奖品：一等奖 ").append(info.firstPrize)
                .append(" / 二等奖 ").append(info.secondPrize)
                .append(" / 三等奖 ").append(info.thirdPrize).append('\n');
        sb.append("我的状态：参与 ").append(info.participated ? "是" : "否")
                .append(" · 转发 ").append(info.reposted ? "是" : "否")
                .append(" · 关注 ").append(info.followed ? "是" : "否");
        if (info.detailUrl != null && !info.detailUrl.isEmpty()) {
            sb.append('\n').append("详情：").append(info.detailUrl);
        }
        return sb.toString();
    }
}

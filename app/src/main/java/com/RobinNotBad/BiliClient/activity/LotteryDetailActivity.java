package com.RobinNotBad.BiliClient.activity;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.ImageView;
import android.widget.TextView;

import com.RobinNotBad.BiliClient.BiliTerminal;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.api.LotteryApi;
import com.RobinNotBad.BiliClient.model.LotteryCard;
import com.RobinNotBad.BiliClient.util.GlideUtil;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.RequestOptions;

import java.util.List;

/** 抽奖动态详情：从本地缓存取卡片，只读展示，提供打开原动态 / 复制链接。 */
public class LotteryDetailActivity extends InstanceActivity {

    private LotteryCard card;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lottery_detail);
        setMenuClick();

        String id = getIntent().getStringExtra("dynamic_id");
        card = findCard(id);
        if (card == null) {
            MsgUtil.showMsgLong("找不到这条抽奖动态");
            finish();
            return;
        }

        TextView name = findViewById(R.id.detail_name);
        TextView time = findViewById(R.id.detail_time);
        TextView badge = findViewById(R.id.detail_badge);
        TextView content = findViewById(R.id.detail_content);
        TextView extra = findViewById(R.id.detail_extra);
        TextView stats = findViewById(R.id.detail_stats);
        ImageView avatar = findViewById(R.id.detail_avatar);
        ImageView cover = findViewById(R.id.detail_cover);

        name.setText(TextUtils.isEmpty(card.ownerName) ? "未知 UP 主" : card.ownerName);
        time.setText(TextUtils.isEmpty(card.pubTime) ? "" : card.pubTime);
        content.setText(TextUtils.isEmpty(card.content) ? "（无文字内容）" : card.content);

        boolean finished = card.status == LotteryApi.STATUS_FINISHED;
        badge.setText(finished ? "已开奖" : "进行中");
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(12f);
        bg.setColor(finished ? Color.parseColor("#FF555555") : Color.parseColor("#FFFB8799"));
        badge.setBackground(bg);

        StringBuilder sb = new StringBuilder();
        sb.append("奖品：").append(TextUtils.isEmpty(card.prize) ? "见原动态" : card.prize).append('\n');
        sb.append("开奖：").append(TextUtils.isEmpty(card.openTime) ? "以原动态为准" : card.openTime).append('\n');
        sb.append("动态 ID：").append(card.dynamicId);
        extra.setText(sb.toString());
        stats.setText("转发 " + card.forwardCount + "   评论 " + card.commentCount
                + "   赞 " + card.likeCount);

        if (!TextUtils.isEmpty(card.ownerFace)) {
            Glide.with(BiliTerminal.context).asDrawable().load(GlideUtil.url(card.ownerFace))
                    .override(72, 72).placeholder(R.mipmap.akari)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .apply(RequestOptions.circleCropTransform()).into(avatar);
        }
        if (!TextUtils.isEmpty(card.cover)) {
            cover.setVisibility(android.view.View.VISIBLE);
            Glide.with(BiliTerminal.context).asDrawable().load(GlideUtil.url(card.cover))
                    .override(320, 180).placeholder(R.mipmap.placeholder)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.NONE).into(cover);
        }

        final String url = LotteryApi.dynamicUrl(card.dynamicId);
        findViewById(R.id.detail_open_btn).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Throwable t) {
                MsgUtil.showMsgLong("没有可用的浏览器");
            }
        });
        findViewById(R.id.detail_copy_btn).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("抽奖动态", url));
            MsgUtil.showMsg("已复制链接");
        });
    }

    private LotteryCard findCard(String id) {
        if (TextUtils.isEmpty(id)) return null;
        List<LotteryCard> list = LotteryApi.loadCache();
        for (LotteryCard c : list) if (id.equals(c.dynamicId)) return c;
        return null;
    }
}

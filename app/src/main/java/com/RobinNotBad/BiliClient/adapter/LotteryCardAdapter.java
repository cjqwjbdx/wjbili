package com.RobinNotBad.BiliClient.adapter;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.RobinNotBad.BiliClient.BiliTerminal;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.api.LotteryApi;
import com.RobinNotBad.BiliClient.model.LotteryCard;
import com.RobinNotBad.BiliClient.util.GlideUtil;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.RequestOptions;

import java.util.List;

/** 抽奖动态流卡片。头像与配图都做小尺寸硬限制，避免 512MB 设备解码大图 OOM。 */
public final class LotteryCardAdapter extends RecyclerView.Adapter<LotteryCardAdapter.Holder> {

    private final List<LotteryCard> cards;
    private OnCardListener listener;

    public interface OnCardListener {
        void onClick(LotteryCard card);

        boolean onLongClick(LotteryCard card);
    }

    public LotteryCardAdapter(List<LotteryCard> cards) {
        this.cards = cards;
    }

    public void setOnCardListener(OnCardListener l) {
        this.listener = l;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.cell_lottery, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        LotteryCard c = cards.get(position);
        h.name.setText(TextUtils.isEmpty(c.ownerName) ? "未知 UP 主" : c.ownerName);
        h.time.setText(TextUtils.isEmpty(c.pubTime) ? "" : c.pubTime);
        h.content.setText(TextUtils.isEmpty(c.content) ? "（无文字内容，点进详情查看原动态）" : c.content);

        boolean finished = c.status == LotteryApi.STATUS_FINISHED;
        h.badge.setText(finished ? "已开奖" : "进行中");
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(12f);
        bg.setColor(finished ? Color.parseColor("#FF555555") : Color.parseColor("#FFFB8799"));
        h.badge.setBackground(bg);

        // 头像 72x72 硬限制 + RGB_565
        if (!TextUtils.isEmpty(c.ownerFace)) {
            Glide.with(BiliTerminal.context).asDrawable()
                    .load(GlideUtil.url(c.ownerFace))
                    .override(72, 72)
                    .placeholder(R.mipmap.akari)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .apply(RequestOptions.circleCropTransform())
                    .into(h.avatar);
        } else {
            h.avatar.setImageResource(R.mipmap.akari);
        }

        // 配图 240x135 硬限制
        if (!TextUtils.isEmpty(c.cover)) {
            h.cover.setVisibility(View.VISIBLE);
            h.cover.setContentDescription("动态配图：" + (c.prize.isEmpty() ? "抽奖动态" : c.prize));
            Glide.with(BiliTerminal.context).asDrawable()
                    .load(GlideUtil.url(c.cover))
                    .override(240, 135)
                    .placeholder(R.mipmap.placeholder)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .into(h.cover);
        } else {
            h.cover.setVisibility(View.GONE);
        }

        boolean hasInfo = !TextUtils.isEmpty(c.prize) || !TextUtils.isEmpty(c.openTime);
        h.info.setVisibility(hasInfo ? View.VISIBLE : View.GONE);
        if (hasInfo) {
            h.prize.setText(TextUtils.isEmpty(c.prize) ? "奖品见原动态" : "奖品  " + c.prize);
            h.open.setText(TextUtils.isEmpty(c.openTime) ? "开奖时间以原动态为准" : "开奖  " + c.openTime);
        }

        h.forward.setText("转发 " + formatCount(c.forwardCount));
        h.comment.setText("评论 " + formatCount(c.commentCount));
        h.like.setText("赞 " + formatCount(c.likeCount));

        h.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onClick(c);
        });
        h.itemView.setOnLongClickListener(v -> listener != null && listener.onLongClick(c));
    }

    private static String formatCount(long n) {
        if (n >= 10000) return (n / 1000) / 10f + "万";
        return Long.toString(n);
    }

    @Override
    public int getItemCount() {
        return cards == null ? 0 : cards.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView avatar, cover;
        final TextView name, time, badge, content, prize, open, forward, comment, like;
        final LinearLayout info;

        Holder(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.lottery_avatar);
            cover = v.findViewById(R.id.lottery_cover);
            name = v.findViewById(R.id.lottery_name);
            time = v.findViewById(R.id.lottery_time);
            badge = v.findViewById(R.id.lottery_badge);
            content = v.findViewById(R.id.lottery_content);
            info = v.findViewById(R.id.lottery_info);
            prize = v.findViewById(R.id.lottery_prize);
            open = v.findViewById(R.id.lottery_open);
            forward = v.findViewById(R.id.lottery_forward);
            comment = v.findViewById(R.id.lottery_comment);
            like = v.findViewById(R.id.lottery_like);
        }
    }
}

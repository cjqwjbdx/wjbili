package com.RobinNotBad.BiliClient.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity;
import com.RobinNotBad.BiliClient.adapter.LotteryCardAdapter;
import com.RobinNotBad.BiliClient.api.LotteryApi;
import com.RobinNotBad.BiliClient.model.LotteryCard;
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager;
import com.RobinNotBad.BiliClient.util.CenterThreadPool;
import com.RobinNotBad.BiliClient.util.MsgUtil;
import com.RobinNotBad.BiliClient.util.ToolsUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 抽奖动态流（wjbili 0.4.0）。
 *
 * <p>不再是「输入 ID 查文本」的表单，而是像刷动态一样的卡片流：
 * 下拉刷新扫描关注动态流、上拉继续翻页、按状态筛选、点卡片进详情、
 * 本地缓存累积（离线也有内容）、支持手动加入一条抽奖动态。
 *
 * <p>所有网络任务都包在 try/catch 内，异常只更新界面文案，
 * 不会冒泡到全局协程调度器（0.3.1 启动卡死的根因）。
 */
public class LotteryActivity extends InstanceActivity {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_RUNNING = 1;
    private static final int FILTER_DONE = 2;
    /** 一次刷新最多扫几页；抽奖动态在关注流里密度低，多扫几页才有内容。 */
    private static final int PAGE_BUDGET = 6;

    private SwipeRefreshLayout swipe;
    private RecyclerView recycler;
    private TextView emptyView;
    private TextView statusView;
    private TextView[] tabs;

    private final List<LotteryCard> allCards = new ArrayList<>();
    private final List<LotteryCard> shown = new ArrayList<>();
    private LotteryCardAdapter adapter;

    private int filter = FILTER_ALL;
    private String nextOffset = "";
    private boolean hasMore = true;
    private boolean loading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lottery);
        setMenuClick();

        swipe = findViewById(R.id.lottery_swipe);
        recycler = findViewById(R.id.lottery_recycler);
        emptyView = findViewById(R.id.lottery_empty);
        statusView = findViewById(R.id.lottery_status);

        recycler.setLayoutManager(new CustomLinearManager(this));
        adapter = new LotteryCardAdapter(shown);
        adapter.setOnCardListener(new LotteryCardAdapter.OnCardListener() {
            @Override
            public void onClick(LotteryCard card) {
                Intent i = new Intent(LotteryActivity.this, LotteryDetailActivity.class);
                i.putExtra("dynamic_id", card.dynamicId);
                startActivity(i);
            }

            @Override
            public boolean onLongClick(LotteryCard card) {
                confirmRemove(card);
                return true;
            }
        });
        recycler.setAdapter(adapter);

        swipe.setOnRefreshListener(() -> refresh(true));
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                if (dy > 0 && !loading && hasMore && !shown.isEmpty()
                        && !rv.canScrollVertically(1)) {
                    refresh(false);
                }
            }
        });

        tabs = new TextView[]{
                findViewById(R.id.lottery_tab_all),
                findViewById(R.id.lottery_tab_running),
                findViewById(R.id.lottery_tab_done)
        };
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            tabs[i].setOnClickListener(v -> switchFilter(index));
        }
        updateTabs();

        findViewById(R.id.lottery_add_btn).setOnClickListener(v -> showAddDialog());
        findViewById(R.id.lottery_refresh_btn).setOnClickListener(v -> {
            nextOffset = "";
            hasMore = true;
            refresh(true);
        });

        // 先渲染本地缓存，保证首屏不是空白；再后台刷新。
        allCards.clear();
        allCards.addAll(LotteryApi.loadCache());
        applyFilter();
        statusView.setText(allCards.isEmpty() ? "本地暂无缓存，正在从动态流查找抽奖…" : "已显示本地缓存，正在刷新…");
        refresh(true);
    }

    private void switchFilter(int index) {
        if (filter == index) return;
        filter = index;
        updateTabs();
        applyFilter();
    }

    private void updateTabs() {
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == filter;
            tabs[i].setTextColor(on ? 0xFFFFFFFF : 0x88FFFFFF);
            tabs[i].setTextSize(13);
            tabs[i].setBackgroundColor(on ? 0xFF333333 : 0x00000000);
        }
    }

    private void applyFilter() {
        shown.clear();
        for (LotteryCard c : allCards) {
            if (filter == FILTER_RUNNING && c.status == LotteryApi.STATUS_FINISHED) continue;
            if (filter == FILTER_DONE && c.status != LotteryApi.STATUS_FINISHED) continue;
            shown.add(c);
        }
        adapter.notifyDataSetChanged();
        if (shown.isEmpty()) {
            emptyView.setVisibility(android.view.View.VISIBLE);
            emptyView.setText("还没有抽奖动态。\n下拉刷新扫描关注动态，或点右上角 + 手动加入一条。");
        } else {
            emptyView.setVisibility(android.view.View.GONE);
        }
    }

    /** @param reset true = 下拉刷新从头扫；false = 上拉加载下一批 */
    private void refresh(boolean reset) {
        if (loading) return;
        loading = true;
        if (reset) {
            nextOffset = "";
            hasMore = true;
        }
        swipe.setRefreshing(true);
        final String start = nextOffset;
        statusView.setText("正在扫描动态流…");

        CenterThreadPool.run(() -> {
            List<LotteryCard> fresh = new ArrayList<>();
            String offset = start;
            boolean more = true;
            int scanned = 0;
            String error = null;
            try {
                LotteryApi.Page page = LotteryApi.loadPage(start, PAGE_BUDGET);
                fresh.addAll(page.cards);
                offset = page.nextOffset;
                more = page.hasMore;
                scanned = page.scanned;
            } catch (Throwable t) {
                error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            }
            final List<LotteryCard> result = fresh;
            final String next = offset;
            final boolean stillMore = more;
            final int count = scanned;
            final String err = error;
            runOnUiThread(() -> {
                loading = false;
                swipe.setRefreshing(false);
                nextOffset = next;
                hasMore = stillMore && err == null;
                if (!result.isEmpty()) {
                    allCards.clear();
                    allCards.addAll(LotteryApi.mergeCache(result));
                    applyFilter();
                }
                if (err != null) {
                    statusView.setText("刷新失败：" + err + "（已保留本地缓存）");
                    if (shown.isEmpty()) {
                        emptyView.setVisibility(android.view.View.VISIBLE);
                        emptyView.setText("暂时取不到动态流：\n" + err
                                + "\n\n可点右上角 + 手动加入抽奖动态链接。");
                    }
                    MsgUtil.showMsgLong(err);
                } else {
                    statusView.setText("扫描 " + count + " 条动态 · 命中 " + result.size()
                            + " 条抽奖 · 本地共 " + allCards.size() + " 条"
                            + (hasMore ? " · 上拉加载更多" : " · 已到末尾"));
                    if (result.isEmpty() && shown.isEmpty()) {
                        emptyView.setVisibility(android.view.View.VISIBLE);
                        emptyView.setText("这批动态里没有抽奖。\n上拉继续翻页，或点右上角 + 手动加入。");
                    }
                }
            });
        });
    }

    private void showAddDialog() {
        final EditText input = new EditText(this);
        input.setHint("粘贴动态链接或 ID");
        input.setSingleLine(true);
        input.setTextColor(0xFFFFFFFF);
        input.setHintTextColor(0x88FFFFFF);
        // 小屏不方便打字：剪贴板里若有 t.bilibili.com 链接或数字 ID，自动预填。
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).getText();
                if (clip != null && !LotteryApi.extractDynamicId(clip.toString()).isEmpty()) {
                    input.setText(clip.toString().trim());
                    input.selectAll();
                }
            }
        } catch (Throwable ignored) {
        }
        FrameLayout box = new FrameLayout(this);
        int pad = ToolsUtil.dp2px(16);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        new AlertDialog.Builder(this)
                .setTitle("加入一条抽奖动态")
                .setMessage("支持 t.bilibili.com 链接或纯数字动态 ID。只读加入，不会自动转发或关注。")
                .setView(box)
                .setPositiveButton("加入", (d, w) -> {
                    String s = input.getText().toString();
                    LotteryCard c = LotteryApi.addManual(s);
                    if (c == null) {
                        MsgUtil.showMsg("没识别到动态 ID");
                        return;
                    }
                    allCards.clear();
                    allCards.addAll(LotteryApi.loadCache());
                    applyFilter();
                    statusView.setText("已加入动态 " + c.dynamicId + " · 点卡片可打开原动态");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmRemove(LotteryCard card) {
        java.util.Set<String> manual = new java.util.HashSet<>(LotteryApi.loadManual());
        if (!manual.contains(card.dynamicId)) {
            MsgUtil.showMsg("这条来自动态流，长按只对手动加入的条目生效");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("移除这条？")
                .setMessage(card.dynamicId)
                .setPositiveButton("移除", (d, w) -> {
                    LotteryApi.removeManual(card.dynamicId);
                    allCards.clear();
                    allCards.addAll(LotteryApi.loadCache());
                    applyFilter();
                })
                .setNegativeButton("取消", null)
                .show();
    }
}

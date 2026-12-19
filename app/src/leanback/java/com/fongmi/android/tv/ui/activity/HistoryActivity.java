package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.Product;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.databinding.ActivityHistoryBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.ui.adapter.HistoryAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.ui.dialog.ConfirmDialog;
import com.fongmi.android.tv.utils.Notify;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

/**
 * 历史记录页：网格展示全部观看记录。
 *
 * <p>批量删除采用「两步式」防误触：先按「批量删除」进入选择模式，
 * 点选要删除的记录（可全选），再按「删除所选」并二次确认。
 * 返回键先退出选择模式，再退出页面。</p>
 */
public class HistoryActivity extends BaseActivity implements HistoryAdapter.OnClickListener {

    private ActivityHistoryBinding mBinding;
    private HistoryAdapter mAdapter;
    private GridLayoutManager mLayoutManager;
    private SpaceItemDecoration mDecoration;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, HistoryActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHistoryBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setRecyclerView();
        getHistory();
    }

    @Override
    protected void initEvent() {
        mBinding.batch.setOnClickListener(this::onBatch);
        mBinding.all.setOnClickListener(this::onSelectAll);
        mBinding.delete.setOnClickListener(this::onDeleteSelected);
    }

    private void setRecyclerView() {
        mBinding.recycler.setHasFixedSize(true);
        mBinding.recycler.setItemAnimator(null);
        mBinding.recycler.setAdapter(mAdapter = new HistoryAdapter(this));
        mBinding.recycler.setLayoutManager(mLayoutManager = new GridLayoutManager(this, Product.getColumn()));
        // 间距必须与卡片宽度同域（Activity 侧）：Product.getSpec 按 16dp×列数预留了间距，
        // 这里若用 dp 重载（Application 侧 density）实占会小于预留，差额堆到行尾 → 右边空一条。
        mBinding.recycler.addItemDecoration(mDecoration = SpaceItemDecoration.ofPx(Product.getColumn(), Product.gap(this)));
    }

    private void getHistory() {
        mAdapter.setItems(History.get(), () -> mBinding.progressLayout.showContent(true, mAdapter.getItemCount()));
    }

    /** 进入/退出批量删除模式。 */
    private void onBatch(View view) {
        boolean enter = !mAdapter.isSelectMode();
        mAdapter.setSelectMode(enter);
        refreshToolbar();
        if (enter) mBinding.all.requestFocus();
        else mBinding.batch.requestFocus();
    }

    private void onSelectAll(View view) {
        boolean selectAll = mAdapter.getSelectedCount() < mAdapter.getItemCount();
        if (selectAll) mAdapter.selectAll();
        else mAdapter.selectNone();
        refreshToolbar();
    }

    private void onDeleteSelected(View view) {
        int count = mAdapter.getSelectedCount();
        if (count == 0) {
            Notify.show(R.string.history_none_selected);
            return;
        }
        ConfirmDialog.create().message(getString(R.string.history_confirm_batch, count)).callback(this::deleteSelected).show(this);
    }

    private void deleteSelected() {
        // R179：删除成功即退出选择态并落焦「批量删除」。旧实现只 removeSelected()+refreshToolbar()：
        // 列表仍有内容时一直停在选择态（显示「全选 / 删除所选(0)」），老人以为没删成功。
        mAdapter.setSelectMode(false);
        mAdapter.removeSelected();
        refreshToolbar();
        mBinding.progressLayout.showContent(true, mAdapter.getItemCount());
        mBinding.batch.requestFocus();
        // 批量删除后广播刷新：首页「最近观看」行需要同步移除已删记录
        RefreshEvent.history();
    }

    /**
     * 外部变化同步：播放进度推进 / 别的页面删记录后，本页要跟着刷新
     * （原来只发不订阅 ⇒ 从详情页回来顺序与内容都是旧的）。
     */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() == RefreshEvent.Type.SIZE) applySizeChange();
        else if (event.getType() == RefreshEvent.Type.HISTORY) getHistory();
    }

    /**
     * R180：海报尺寸档位变化后就地更新列数与卡片尺寸（不重建 Activity、不重新查库、不闪白）。
     *
     * <p>调用来自 {@code RefreshEvent.SIZE}（列表页存活期间随时可能到达）。列数改
     * {@link GridLayoutManager} 与 {@link SpaceItemDecoration} 的 spanCount；尺寸由
     * {@code HistoryAdapter#onBindViewHolder} 每次绑定重算，这里只需重绑并通知重新布局。
     * 记录首个可见项与焦点项 key，更新后尽量滚回/落焦到同一项，避免老人视线与焦点被甩走。</p>
     */
    private void applySizeChange() {
        if (isFinishing() || isDestroyed() || mBinding == null) return;
        if (mBinding.recycler.isComputingLayout()) {
            mBinding.recycler.post(this::applySizeChange);
            return;
        }
        int column = Product.getColumn();
        String focusKey = focusedKey();
        int first = mLayoutManager.findFirstVisibleItemPosition();
        String anchorKey = first != RecyclerView.NO_POSITION && first < mAdapter.getItemCount() ? mAdapter.getItem(first).getKey() : null;
        if (mLayoutManager.getSpanCount() != column) mLayoutManager.setSpanCount(column);
        if (mDecoration.setSpanCount(column)) mBinding.recycler.invalidateItemDecorations();
        mAdapter.notifyDataSetChanged();
        markSizeApplied();
        restoreAfterSize(anchorKey, focusKey);
    }

    private String focusedKey() {
        int pos = focusedPosition();
        return pos == RecyclerView.NO_POSITION || pos >= mAdapter.getItemCount() ? null : mAdapter.getItem(pos).getKey();
    }

    private int focusedPosition() {
        View focused = getCurrentFocus();
        if (focused == null) return RecyclerView.NO_POSITION;
        View child = focused;
        while (child != null && child.getParent() != mBinding.recycler) {
            child = child.getParent() instanceof View parent ? parent : null;
        }
        return child == null ? RecyclerView.NO_POSITION : mBinding.recycler.getChildAdapterPosition(child);
    }

    private int indexOfKey(String key) {
        if (key == null) return -1;
        for (int i = 0; i < mAdapter.getItemCount(); i++) {
            if (key.equals(mAdapter.getItem(i).getKey())) return i;
        }
        return -1;
    }

    private void restoreAfterSize(String anchorKey, String focusKey) {
        if (anchorKey == null && focusKey == null) return;
        mBinding.recycler.post(() -> {
            if (isFinishing() || isDestroyed() || mBinding == null) return;
            int focus = indexOfKey(focusKey);
            int anchor = indexOfKey(anchorKey);
            if (focus >= 0) {
                mBinding.recycler.scrollToPosition(focus);
                mBinding.recycler.post(() -> {
                    if (isFinishing() || isDestroyed() || mBinding == null) return;
                    RecyclerView.ViewHolder holder = mBinding.recycler.findViewHolderForAdapterPosition(focus);
                    if (holder != null) holder.itemView.requestFocus();
                });
            } else if (anchor >= 0) {
                mBinding.recycler.scrollToPosition(anchor);
            }
        });
    }

    /** 切换按钮显隐与文案：普通态只有「批量删除」；选择态显示「全选/取消全选」与「删除所选(n)」。 */
    private void refreshToolbar() {
        boolean selectMode = mAdapter.isSelectMode();
        int count = mAdapter.getSelectedCount();
        mBinding.batch.setText(selectMode ? R.string.history_batch_on : R.string.history_batch);
        mBinding.all.setVisibility(selectMode ? View.VISIBLE : View.GONE);
        mBinding.all.setText(selectAllText());
        mBinding.delete.setVisibility(selectMode ? View.VISIBLE : View.GONE);
        mBinding.delete.setText(getString(R.string.history_delete_selected_n, count));
        mBinding.hint.setVisibility(selectMode ? View.VISIBLE : View.GONE);
    }

    private int selectAllText() {
        return mAdapter.getSelectedCount() < mAdapter.getItemCount() ? R.string.history_select_all : R.string.history_select_none;
    }

    @Override
    public void onItemClick(History item) {
        if (mAdapter.isSelectMode()) {
            mAdapter.toggle(item);
            refreshToolbar();
            return;
        }
        VideoActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic(), null, false, true);
    }

    @Override
    protected void onBackInvoked() {
        if (mAdapter.isSelectMode()) {
            mAdapter.setSelectMode(false);
            refreshToolbar();
        } else {
            super.onBackInvoked();
        }
    }
}

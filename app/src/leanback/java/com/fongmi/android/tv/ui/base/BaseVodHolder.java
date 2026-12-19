package com.fongmi.android.tv.ui.base;

import android.view.View;

import androidx.leanback.widget.Presenter;

import com.fongmi.android.tv.bean.Vod;

public abstract class BaseVodHolder extends Presenter.ViewHolder {

    public BaseVodHolder(View view) {
        super(view);
    }

    /**
     * 按当前海报尺寸档位重新套用卡片尺寸（R180）。
     *
     * <p>卡片尺寸不再只在 {@code onCreateViewHolder} 算一次：海报尺寸切换后列表会就地重排，
     * 且 RecyclerView 池里的旧 Holder 会被复用，因此每次 {@code onBindViewHolder} 都要重算。
     * 纯图片横条（{@code VodListHolder}）无封面尺寸，沿用默认空实现。</p>
     */
    public BaseVodHolder size(int[] size) {
        return this;
    }

    public abstract void initView(Vod item);

    public abstract void unbind();
}

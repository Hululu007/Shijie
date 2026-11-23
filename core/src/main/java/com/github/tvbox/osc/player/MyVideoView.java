package com.github.tvbox.osc.player;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.tvbox.osc.util.ImgUtil;

import master.flame.danmaku.controller.DrawHandler;
import master.flame.danmaku.danmaku.model.BaseDanmaku;
import master.flame.danmaku.danmaku.model.DanmakuTimer;
import master.flame.danmaku.ui.widget.DanmakuView;
import xyz.doikki.videoplayer.player.AbstractPlayer;
import xyz.doikki.videoplayer.player.VideoView;

public class MyVideoView extends VideoView implements DrawHandler.Callback {
    public interface DanmuSeekListener {
        void onDanmuSeek(long position);
    }

    private DanmakuView danmuView;
    private ImageView artworkView;
    private DanmuSeekListener danmuSeekListener;
    private volatile long danmuClockPosition;


    public MyVideoView(@NonNull Context context) {
        super(context, null);
    }

    public MyVideoView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs, 0);
    }

    public MyVideoView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public AbstractPlayer getMediaPlayer() {
        return mMediaPlayer;
    }

    public void setArtwork(String url) {
        if (TextUtils.isEmpty(url)) {
            clearArtwork();
            return;
        }
        if (artworkView == null) {
            artworkView = new ImageView(getContext());
            artworkView.setBackgroundColor(android.graphics.Color.BLACK);
            artworkView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            artworkView.setClickable(false);
            artworkView.setFocusable(false);
            int index = mRenderView == null ? 0 : Math.min(1, mPlayerContainer.getChildCount());
            mPlayerContainer.addView(artworkView, index, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        }
        artworkView.setVisibility(VISIBLE);
        ImgUtil.load(url, artworkView, 0, 0, 0, "", ImageView.ScaleType.FIT_CENTER);
    }

    public void clearArtwork() {
        if (artworkView != null) {
            artworkView.setVisibility(GONE);
            artworkView.setImageDrawable(null);
        }
    }

    public int[] getVideoSize() {
        return mVideoSize;
    }

    /** 当前画面截图，TextureView 渲染时可用 */
    public android.graphics.Bitmap doScreenShot() {
        return mRenderView == null ? null : mRenderView.doScreenShot();
    }

    /** SurfaceView 渲染层，供 PixelCopy 抓帧 */
    public android.view.SurfaceView getSurfaceView() {
        return mRenderView instanceof android.view.SurfaceView ? (android.view.SurfaceView) mRenderView : null;
    }

    /** 收起/恢复画面层，SurfaceView 不吃 alpha */
    public void setRenderViewVisible(boolean visible) {
        if (mRenderView != null) {
            mRenderView.getView().setVisibility(visible ? VISIBLE : GONE);
        }
    }

    public long getPlaybackPosition() {
        return mCurrentPosition;
    }

    @Override
    public long getCurrentPosition() {
        long position = super.getCurrentPosition();
        if (position > 0) danmuClockPosition = position;
        return position;
    }

    /** 弹幕时钟用：最近一次读到的播放位置，不走播放器，弹幕线程可以随便读 */
    public long getDanmuClockPosition() {
        return danmuClockPosition;
    }

    @Override
    public void seekTo(long pos) {
        super.seekTo(pos);
        if (danmuSeekListener != null) {
            danmuSeekListener.onDanmuSeek(pos);
        } else if (haveDanmu()) {
            danmuView.seekTo(pos);
        }
    }

    @Override
    public void resume() {
        super.resume();
        syncDanmu();
    }

    @Override
    public void start() {
        super.start();
        syncDanmu();
    }

    /** 弹幕时钟对齐交给 DanmakuSync，这里只恢复；seekTo 会清屏 */
    private void syncDanmu() {
        if (danmuView == null || !danmuView.isPrepared()) return;
        danmuView.resume();
    }

    @Override
    public void pause() {
        super.pause();
        if (haveDanmu()) danmuView.pause();
    }

    @Override
    public void release() {
        super.release();
        if (haveDanmu()) danmuView.release();
    }

    private boolean haveDanmu() {
        return danmuView != null && danmuView.isPrepared();
    }

    public void setDanmuView(DanmakuView view) {
        danmuView = view;
        if (danmuView != null) danmuView.setCallback(this);
    }

    public DanmakuView getDanmuView() {
        return danmuView;
    }

    public void setDanmuSeekListener(DanmuSeekListener listener) {
        danmuSeekListener = listener;
    }

    @Override
    public void prepared() {
        post(() -> {
            if (!isPlaying()) return;
            syncDanmu();
        });
    }

    @Override
    public void updateTimer(DanmakuTimer timer) {
    }

    @Override
    public void danmakuShown(BaseDanmaku danmaku) {
    }

    @Override
    public void drawingFinished() {
    }
}

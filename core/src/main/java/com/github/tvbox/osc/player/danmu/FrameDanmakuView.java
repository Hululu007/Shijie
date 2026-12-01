package com.github.tvbox.osc.player.danmu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.tvbox.osc.util.LOG;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 逐帧弹幕层。逻辑都在 {@link FrameDanmakuEngine}，这里只管把它放到哪条线程、画到哪块画布：
 *
 * - 视频走 SurfaceView 时：透明 TextureView 将弹幕合成到播放器窗口中，保留视频四周的黑底，
 *   弹幕仍在独立线程上按 vsync 绘制。
 * - 视频走 TextureView 时：直接在窗口画布上绘制，跟主线程出帧。
 *
 * 对外方法都在主线程调用，内部转到引擎所在线程。
 */
public final class FrameDanmakuView extends FrameLayout {

    /** 弹幕层读取播放状态的来源，只在主线程调用 */
    public interface PlaybackSource {
        long positionMs();

        boolean isPlaying();

        float speed();
    }

    private interface Layer {
        View view();

        /** 在引擎线程上执行 */
        void run(Runnable task);

        /** 停掉并等引擎线程放手 */
        void dispose();
    }

    private static final long SAMPLE_INTERVAL_MS = 250L;
    /** 播放器说在播、但位置还没动：加密采样，起步误差不超过一个采样间隔 */
    private static final long START_SAMPLE_INTERVAL_MS = 40L;

    private final FrameDanmakuEngine engine;
    private final Runnable sampleTask = this::sampleAndReschedule;
    private PlaybackSource source;
    private Layer layer;
    private boolean surfaceMode = true;
    private boolean suppressed;
    private boolean hasContent;
    private boolean sampling;
    private boolean statsEnabled;

    public FrameDanmakuView(Context context) {
        this(context, null);
    }

    public FrameDanmakuView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        engine = new FrameDanmakuEngine(getResources().getDisplayMetrics().density, FrameConfig.fromSettings());
        installLayer();
    }

    // ------------------------------------------------------------------ 对外接口

    /**
     * 视频画面是否走 SurfaceView。是：弹幕用独立渲染线程；否：直接在窗口画布上绘制。
     * 切换时屏上弹幕按当前时间重建。
     */
    public void setSurfaceMode(boolean surface) {
        if (surfaceMode == surface && layer != null) return;
        surfaceMode = surface;
        installLayer();
    }

    /** 小窗等场景临时收起，内容和时钟保留 */
    public void setSuppressed(boolean value) {
        if (suppressed == value) return;
        suppressed = value;
        if (layer != null) layer.view().setVisibility(value ? INVISIBLE : VISIBLE);
        updateEngineVisibility();
    }

    public void setPlaybackSource(PlaybackSource source) {
        this.source = source;
        sampleSoon();
    }

    /** 开发调试：每 5 秒在日志里输出一次帧节奏统计 */
    public void setStatsEnabled(boolean enabled) {
        statsEnabled = enabled;
        run(() -> engine.setStatsEnabled(enabled));
    }

    public long currentTimeMs() {
        return engine.publishedTimeMs;
    }

    void setConfig(FrameConfig next) {
        run(() -> engine.setConfig(next));
    }

    void setComments(FrameComments data) {
        hasContent = true;
        run(() -> engine.setComments(data));
        sampleSoon();
    }

    void setLiveMode() {
        hasContent = true;
        run(engine::setLiveMode);
        sampleSoon();
    }

    void addLive(String text, int type, int color, float fontSize) {
        int index = (int) (System.currentTimeMillis() & 0x7fffffff);
        run(() -> engine.addLive(text, type, color, fontSize, index));
    }

    void clearContent() {
        hasContent = false;
        stopSampling();
        run(engine::clearContent);
    }

    void notifySeek(long positionMs) {
        long ns = System.nanoTime();
        run(() -> engine.onSeek(positionMs, ns));
        sampleSoon();
    }

    void notifyPlay() {
        sampleSoon();
    }

    void notifyPause() {
        long ns = System.nanoTime();
        run(() -> engine.onPause(ns));
        sampleSoon();
    }

    void notifySpeed(float speed) {
        long ns = System.nanoTime();
        run(() -> engine.onSpeed(speed, ns));
    }

    void release() {
        hasContent = false;
        stopSampling();
        if (layer != null) {
            Layer old = layer;
            old.run(engine::release);
            old.dispose();
            removeView(old.view());
            layer = null;
        }
    }

    // ------------------------------------------------------------------ 生命周期

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (layer == null) installLayer();
        Display display = getDisplay();
        if (display != null) engine.refreshRate = display.getRefreshRate();
        sampleSoon();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSampling();
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        updateEngineVisibility();
        if (isVisible) sampleSoon();
    }

    private void updateEngineVisibility() {
        boolean visible = isShown() && getWindowVisibility() == VISIBLE && !suppressed;
        run(() -> engine.setVisible(visible));
    }

    private void installLayer() {
        Layer old = layer;
        if (old != null) {
            old.dispose();
            removeView(old.view());
        }
        layer = surfaceMode ? new ThreadedLayer(getContext()) : new WindowLayer(getContext());
        View view = layer.view();
        view.setVisibility(suppressed ? INVISIBLE : VISIBLE);
        addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        updateEngineVisibility();
        boolean stats = statsEnabled;
        run(() -> {
            engine.setStatsEnabled(stats);
            engine.resetSurface();
        });
    }

    private void run(Runnable task) {
        if (layer != null) layer.run(task);
    }

    // ------------------------------------------------------------------ 采样（主线程读播放器）

    private void sampleSoon() {
        if (!isAttachedToWindow() || !hasContent) return;
        sampling = true;
        removeCallbacks(sampleTask);
        post(sampleTask);
    }

    private void stopSampling() {
        sampling = false;
        removeCallbacks(sampleTask);
    }

    private void sampleAndReschedule() {
        if (!sampling || !isAttachedToWindow() || !hasContent) {
            sampling = false;
            return;
        }
        PlaybackSource src = source;
        if (src != null) {
            try {
                long pos = src.positionMs();
                boolean playing = src.isPlaying();
                float speed = src.speed();
                long ns = System.nanoTime();
                run(() -> engine.onSample(pos, playing, speed, ns));
            } catch (Throwable ignored) {
            }
        }
        postDelayed(sampleTask, engine.waitingForStart ? START_SAMPLE_INTERVAL_MS : SAMPLE_INTERVAL_MS);
    }

    // ------------------------------------------------------------------ 窗口模式

    private final class WindowLayer extends View implements Layer, FrameDanmakuEngine.Host {
        private final Choreographer.FrameCallback callback = this::onFrame;
        private final Runnable wake = this::requestFrame;
        private boolean scheduled;
        private boolean disposed;

        WindowLayer(Context context) {
            super(context);
            setWillNotDraw(false);
            engine.setHost(this, "window");
        }

        @Override
        public View view() {
            return this;
        }

        @Override
        public void run(Runnable task) {
            if (disposed) return;
            if (Looper.myLooper() == Looper.getMainLooper()) task.run();
            else post(task);
        }

        @Override
        public void dispose() {
            disposed = true;
            Choreographer.getInstance().removeFrameCallback(callback);
            removeCallbacks(wake);
            scheduled = false;
        }

        @Override
        public void requestFrame() {
            if (scheduled || disposed) return;
            scheduled = true;
            removeCallbacks(wake);
            Choreographer.getInstance().postFrameCallback(callback);
        }

        @Override
        public void wakeAfter(long delayMs) {
            removeCallbacks(wake);
            postDelayed(wake, delayMs);
        }

        private void onFrame(long ns) {
            scheduled = false;
            if (disposed) return;
            long next = engine.frame(ns);
            if (engine.consumeDirty()) invalidate();
            if (next == FrameDanmakuEngine.NEXT_VSYNC) requestFrame();
            else if (next > 0) wakeAfter(next);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            engine.setSize(w, h);
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (!disposed) engine.draw(canvas, canvas.isHardwareAccelerated());
        }
    }

    // ------------------------------------------------------------------ 独立渲染线程

    private final class ThreadedLayer extends TextureView implements Layer, TextureView.SurfaceTextureListener,
            FrameDanmakuEngine.Host {
        private final HandlerThread thread;
        private final Handler handler;
        private final Choreographer.FrameCallback callback = this::onFrame;
        private final Runnable wake = this::requestFrame;
        private Choreographer choreographer;
        /** 仅渲染线程读写 */
        private Surface surface;
        private boolean scheduled;
        private volatile boolean disposed;

        ThreadedLayer(Context context) {
            super(context);
            // 全尺寸 SurfaceView 会连视频外的黑边也挖穿。TextureView 只混合弹幕像素。
            setOpaque(false);
            setSurfaceTextureListener(this);
            thread = new HandlerThread("danmaku-render", Process.THREAD_PRIORITY_DISPLAY);
            thread.start();
            handler = new Handler(thread.getLooper());
            handler.post(() -> {
                choreographer = Choreographer.getInstance();
                engine.setHost(this, "surface");
            });
        }

        @Override
        public View view() {
            return this;
        }

        @Override
        public void run(Runnable task) {
            if (disposed) return;
            if (Looper.myLooper() == thread.getLooper()) task.run();
            else handler.post(task);
        }

        @Override
        public void dispose() {
            setSurfaceTextureListener(null);
            // 排在已投递的任务之后：先把交代下去的事（比如 release）做完再停
            runBlocking(() -> {
                disposed = true;
                if (choreographer != null) choreographer.removeFrameCallback(callback);
                handler.removeCallbacks(wake);
                releaseSurface();
                scheduled = false;
                engine.setHost(null, "");
            });
            disposed = true;
            thread.quitSafely();
        }

        private void runBlocking(Runnable task) {
            if (Looper.myLooper() == thread.getLooper()) {
                task.run();
                return;
            }
            CountDownLatch latch = new CountDownLatch(1);
            Runnable wrapped = () -> {
                try {
                    task.run();
                } finally {
                    latch.countDown();
                }
            };
            if (!handler.post(wrapped)) return;
            try {
                latch.await(500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void requestFrame() {
            if (scheduled || disposed || choreographer == null) return;
            scheduled = true;
            handler.removeCallbacks(wake);
            choreographer.postFrameCallback(callback);
        }

        @Override
        public void wakeAfter(long delayMs) {
            handler.removeCallbacks(wake);
            handler.postDelayed(wake, delayMs);
        }

        private void onFrame(long ns) {
            scheduled = false;
            if (disposed) return;
            long next = engine.frame(ns);
            if (engine.consumeDirty()) present();
            if (next == FrameDanmakuEngine.NEXT_VSYNC) requestFrame();
            else if (next > 0) wakeAfter(next);
        }

        private void present() {
            Surface target = surface;
            if (target == null || !target.isValid()) return;
            Canvas canvas;
            try {
                canvas = target.lockHardwareCanvas();
            } catch (Throwable th) {
                LOG.e("frame-danmaku lock canvas: " + th.getMessage());
                return;
            }
            try {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                engine.draw(canvas, true);
            } finally {
                try {
                    target.unlockCanvasAndPost(canvas);
                } catch (Throwable th) {
                    LOG.e("frame-danmaku post canvas: " + th.getMessage());
                }
            }
        }

        private void releaseSurface() {
            if (surface != null) {
                surface.release();
                surface = null;
            }
        }

        @Override
        public void onSurfaceTextureAvailable(@NonNull SurfaceTexture texture, int width, int height) {
            run(() -> {
                surface = new Surface(texture);
                engine.setSize(width, height);
                engine.resetSurface();
            });
        }

        @Override
        public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture texture, int width, int height) {
            run(() -> {
                engine.setSize(width, height);
                engine.resetSurface();
            });
        }

        @Override
        public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture texture) {
            // 排在已投递的绘制之后释放，避免主线程提前回收正在使用的纹理。
            run(() -> {
                releaseSurface();
                texture.release();
                engine.setSize(0, 0);
            });
            return false;
        }

        @Override
        public void onSurfaceTextureUpdated(@NonNull SurfaceTexture texture) {
        }
    }
}

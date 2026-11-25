package com.github.tvbox.osc.player.danmu;

import android.text.TextUtils;
import android.view.View;

import com.github.tvbox.osc.api.DanmakuApi;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.LOG;

import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import master.flame.danmaku.danmaku.model.AbsDanmakuSync;
import master.flame.danmaku.danmaku.model.BaseDanmaku;
import master.flame.danmaku.danmaku.model.IDanmakus;
import master.flame.danmaku.danmaku.model.IDisplayer;
import master.flame.danmaku.danmaku.model.android.DanmakuContext;
import master.flame.danmaku.danmaku.model.android.Danmakus;
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser;
import master.flame.danmaku.danmaku.util.DanmakuUtils;
import master.flame.danmaku.ui.widget.DanmakuView;
import xyz.doikki.videoplayer.player.VideoView;

public class DanmuLoadController implements DanmuController {
    public interface LoadCallback {
        void onFailed();

        /** 解析完成后的实际条数，壳层用它弹“已加载 N 条弹幕”。 */
        default void onLoaded(int count) {
        }
    }

    private final MyVideoView videoView;
    private final DanmuStateListener controller;
    private final DanmakuView danmuView;
    private final DanmakuContext danmakuContext;
    private final AtomicInteger loadSeq = new AtomicInteger();
    /** 引擎时钟与视频进度的容差，超过才对齐 */
    private static final long CLOCK_TOLERANCE_MS = 800L;
    /** 时钟同步阈值，引擎要求不小于 1000ms，太小会频繁重排同屏弹幕 */
    private static final long CLOCK_SYNC_THRESHOLD_MS = 1000L;
    private ExecutorService executor;
    private String danmuText = "";
    private String danmuTitle = "";
    private String danmuEpisode = "";
    private int startedSeq = -1;
    private boolean pendingPrepare;
    private boolean temporarilyClosed;
    private LoadCallback loadCallback;
    /** 上一次解析到的弹幕条数，给播放器提示用 */
    public volatile int lastDanmakuCount;
    private volatile int seekGeneration;
    private volatile long pendingSeekPosition = -1;
    /** WS 实时弹幕模式下已推入的条数；连接成功即可加载，没有预知的总量 */
    public volatile int liveDanmakuCount;
    /** WS 实时弹幕模式：danmaku 地址是 ws:// 或 danmaku: 前缀时置位 */
    private volatile boolean liveMode;

    public DanmuLoadController(MyVideoView videoView, DanmuStateListener controller, DanmakuView danmuView) {
        this.videoView = videoView;
        this.controller = controller;
        this.danmuView = danmuView;
        this.danmakuContext = DanmakuContext.create();
        this.danmakuContext.setCacheStuffer(new EffectCacheStuffer(), null);
        bindClockSync();
        if (this.videoView != null) {
            this.videoView.setDanmuView(this.danmuView);
            this.videoView.setDanmuSeekListener(this::onDanmuSeek);
        }
        if (danmuView instanceof DanmakuFlagsHook) {
            ((DanmakuFlagsHook) danmuView).setFlagsApplier(this::applyEngineParams);
        }
        applySettings(false);
    }

    /**
     * 弹幕时钟跟随视频进度。引擎自带时钟按真实时间走，1.25x 以上倍速、长按快进、缓冲
     * 之后都会落在视频后面；之前靠 seekTo 追进度会把同屏弹幕全部清掉再重新滚入，
     * 走引擎的 sync 通道只重排运行中条目的时间轴，画面不中断。
     */
    private void bindClockSync() {
        danmakuContext.setDanmakuSync(new AbsDanmakuSync() {
            @Override
            public long getUptimeMillis() {
                // 没起播时返回引擎自己的时间，等于不参与同步
                if (videoView == null || danmuView == null) return 0;
                long position = videoView.getDanmuClockPosition();
                return position > 0 ? position : danmuView.getCurrentTime();
            }

            @Override
            public int getSyncState() {
                return SYNC_STATE_PLAYING;
            }

            @Override
            public long getThresholdTimeMills() {
                return CLOCK_SYNC_THRESHOLD_MS;
            }
        });
    }

    public void applySettings(boolean reload) {
        if (danmuView == null || danmakuContext == null) return;
        if (!DanmuHelper.isOpen()) {
            releaseView();
            if (controller != null) controller.setHasDanmu(!TextUtils.isEmpty(danmuText));
            return;
        }
        applyEngineParams();
        // WS 实时弹幕没有数据体可重载，参数直接生效即可
        if (reload && !liveMode && !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen()) {
            prepare(danmuText);
        }
    }

    /**
     * 按落盘设置下发显示参数。弹幕层重建（关掉再打开、切集、重新 prepare）后引擎是全新的，
     * 而参数只在会话开始时推过一次，所以每次绘制前再补发一遍。
     */
    private void applyEngineParams() {
        if (danmuView == null || danmakuContext == null) return;
        pushParams(DanmuHelper.getMaxLine(), DanmuHelper.getSpeed(), DanmuHelper.getAlpha(),
                DanmuHelper.getSizeScale(), DanmuHelper.getStroke(), DanmuHelper.getMargin());
        applyStyle();
    }

    /**
     * 移动端滑条拖动时的实时预览：参数直推引擎，不读 Hawk、不落盘、不重载。
     * 与 applySettings 的区别仅在于参数来源，绘制逻辑完全一致。
     */
    public void applyLiveSettings(int maxLine, float speed, float alpha, float scale, int stroke, int margin) {
        pushParams(maxLine, speed, alpha, scale, stroke, margin);
    }

    private void pushParams(int maxLine, float speed, float alpha, float scale, int stroke, int margin) {
        if (danmuView == null || danmakuContext == null) return;
        HashMap<Integer, Integer> maxLines = new HashMap<>();
        maxLines.put(BaseDanmaku.TYPE_FIX_TOP, maxLine);
        maxLines.put(BaseDanmaku.TYPE_SCROLL_RL, maxLine);
        maxLines.put(BaseDanmaku.TYPE_SCROLL_LR, maxLine);
        maxLines.put(BaseDanmaku.TYPE_FIX_BOTTOM, maxLine);
        danmakuContext.setMaximumLines(maxLines)
                .setScrollSpeedFactor(speed)
                .setDanmakuTransparency(alpha)
                .setScaleTextSize(scale);
        applyStroke(stroke);
        danmakuContext.setDanmakuMargin(margin);
    }

    /** 描边宽度 + 描边/阴影样式；宽度为 0 时不描边 */
    private void applyStroke(float width) {
        if (width <= 0) {
            danmakuContext.setDanmakuStyle(IDisplayer.DANMAKU_STYLE_NONE);
        } else if (DanmuHelper.getStrokeStyle() == DanmuStyle.STROKE_SHADOW) {
            danmakuContext.setDanmakuStyle(IDisplayer.DANMAKU_STYLE_SHADOW, width + 1.5f);
        } else {
            danmakuContext.setDanmakuStyle(IDisplayer.DANMAKU_STYLE_STROKEN, width);
        }
    }

    private int appliedStyleVersion = -1;

    /**
     * 配色/字体变化后让引擎重画：字体走 setTypeface（会重测宽度），配色没有对应的引擎参数，
     * 借 DANMAKU_STYLE 的配置变更通知清空并重建全部缓存位图，屏幕上的弹幕随即换色。
     */
    private void applyStyle() {
        DanmuStyle style = DanmuStyle.current();
        if (style.version == appliedStyleVersion) return;
        appliedStyleVersion = style.version;
        danmakuContext.setTypeface(style.typeface());
        danmakuContext.mGlobalFlagValues.updateMeasureFlag();
        applyStroke(DanmuHelper.getStroke());
    }

    /** 外观设置（配色、色池、字体、描边样式）改动后调用，不重载弹幕 */
    public void applyStyleSettings() {
        if (danmuView == null || danmakuContext == null) return;
        applyStyle();
    }

    public void check(String danmu) {
        check(danmu, "", "");
    }

    public void check(String danmu, String title, String episode) {
        check(danmu, title, episode, null);
    }

    public void check(String danmu, String title, String episode, LoadCallback callback) {
        DanmakuApi.cancel();
        loadCallback = callback;
        seekGeneration++;
        pendingSeekPosition = -1;
        temporarilyClosed = false;
        danmuText = TextUtils.isEmpty(danmu) ? "" : danmu.trim();
        danmuTitle = TextUtils.isEmpty(title) ? "" : title;
        danmuEpisode = TextUtils.isEmpty(episode) ? "" : episode;
        liveMode = isWsDanmakuUrl(danmuText);
        liveDanmakuCount = 0;
        releaseView();
        // 设置页里改过外观的话，新弹幕源加载时补上
        if (danmakuContext != null) applyStyle();
        boolean hasDanmu = !TextUtils.isEmpty(danmuText);
        if (controller != null) controller.setHasDanmu(hasDanmu);
        if (!hasDanmu || !DanmuHelper.isOpen()) {
            if (danmuView != null) danmuView.setVisibility(View.GONE);
            return;
        }
        if (danmuView != null) danmuView.setVisibility(View.VISIBLE);
        // WS 实时弹幕：没有可解析的数据体，用一个空 parser 把弹幕引擎 prepare 起来
        // （引擎 prepared 后 addDanmaku 才会绘制），等播放器就绪后收流
        if (liveMode) {
            if (isVideoReady()) {
                prepareLiveView();
            } else {
                pendingPrepare = true;
            }
            return;
        }
        if (!isVideoReady()) {
            pendingPrepare = true;
            return;
        }
        prepare(danmuText);
    }

    /** WS 实时弹幕专用：空数据源 prepare，弹幕层就绪后 addLiveDanmaku 的条目才会绘制 */
    private void prepareLiveView() {
        if (danmuView == null || danmakuContext == null) return;
        final int seq = loadSeq.get();
        danmuView.post(() -> {
            if (seq != loadSeq.get() || danmakuContext == null) return;
            try {
                danmuView.release();
                if (videoView != null) videoView.setDanmuView(danmuView);
                danmuView.prepare(new BaseDanmakuParser() {
                    @Override
                    public IDanmakus parse() {
                        return new Danmakus(IDanmakus.ST_BY_TIME);
                    }
                }, danmakuContext);
                danmuView.setVisibility(DanmuHelper.isOpen() ? View.VISIBLE : View.GONE);
                startIfReady(seq);
            } catch (Throwable th) {
                LOG.e("echo-danmu ws prepare error: " + th.getMessage());
            }
        });
    }

    /** danmaku 地址是否为 WS 实时弹幕：ws:// 或 wss://，允许 danmaku: 前缀 */
    public static boolean isWsDanmakuUrl(String url) {
        if (TextUtils.isEmpty(url)) return false;
        String trimmed = url.trim();
        if (trimmed.startsWith("danmaku:")) {
            trimmed = trimmed.substring("danmaku:".length()).trim();
        }
        return trimmed.startsWith("ws://") || trimmed.startsWith("wss://");
    }

    /** WS 实时弹幕模式标记（PlayerSession 据此决定是否起 WebSocket 连接） */
    public boolean isLiveMode() {
        return liveMode;
    }

    /**
     * 推入一条 WS 实时弹幕：
     * progress=0 表示立即显示，用弹幕引擎当前时间定时；mode 映射 b 站类型，
     * 颜色/字号来自消息字段，随机/渐变配色由 StyledCacheStuffer 在绘制时套用。
     */
    public void addLiveDanmaku(String content, int mode, int color, float fontSize) {
        if (danmuView == null || danmakuContext == null || !liveMode) return;
        String text = content == null ? "" : content.trim();
        if (text.isEmpty() || !DanmuHelper.isOpen()) return;
        try {
            int type;
            switch (mode) {
                case 4: type = BaseDanmaku.TYPE_FIX_BOTTOM; break;
                case 5: type = BaseDanmaku.TYPE_FIX_TOP; break;
                case 7: type = BaseDanmaku.TYPE_SPECIAL; break;
                default: type = BaseDanmaku.TYPE_SCROLL_RL; break;
            }
            if (type == BaseDanmaku.TYPE_SPECIAL) return; // 引擎特殊弹幕需要运动轨迹，WS 简报里没有，跳过
            BaseDanmaku item = danmakuContext.mDanmakuFactory.createDanmaku(type, danmakuContext);
            if (item == null) return;
            float density = danmuView.getResources().getDisplayMetrics().density;
            item.setTime(danmuView.getCurrentTime());
            item.textSize = (fontSize > 0 ? fontSize : 25f) * Math.max(1.0f, density - 0.6f);
            // 原色入库，随机/渐变配色在绘制时套用（StyledCacheStuffer）
            item.textColor = (int) ((0x00000000ff000000L | (long) (color == 0 ? 16777215 : color)) & 0x00000000ffffffffL);
            item.textShadowColor = item.textColor <= android.graphics.Color.BLACK
                    ? android.graphics.Color.WHITE : android.graphics.Color.BLACK;
            item.flags = danmakuContext.mGlobalFlagValues;
            item.index = (int) (System.currentTimeMillis() & 0x7fffffff);
            DanmakuUtils.fillText(item, text);
            danmuView.addDanmaku(item);
            liveDanmakuCount++;
            if (danmuView.getVisibility() != View.VISIBLE) danmuView.setVisibility(View.VISIBLE);
        } catch (Throwable th) {
            LOG.e("echo-danmu ws add error: " + th.getMessage());
        }
    }

    public void startIfReady() {
        if (pendingPrepare && !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen()
                && videoView != null && videoView.isPlaying()) {
            pendingPrepare = false;
            if (liveMode) {
                // WS 弹幕等的是播放器就绪后空 prepare 弹幕引擎，没有数据体
                prepareLiveView();
                return;
            }
            prepare(danmuText);
            return;
        }
        startIfReady(loadSeq.get());
    }

    public void reset() {
        DanmakuApi.cancel();
        seekGeneration++;
        pendingSeekPosition = -1;
        temporarilyClosed = false;
        danmuText = "";
        danmuTitle = "";
        danmuEpisode = "";
        pendingPrepare = false;
        loadCallback = null;
        loadSeq.incrementAndGet();
        startedSeq = -1;
        if (controller != null) controller.setHasDanmu(false);
        releaseView();
    }

    public void close() {
        DanmakuApi.cancel();
        loadSeq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        pendingPrepare = false;
        releaseView();
    }

    /**
     * 开关弹幕：方向以落盘的开关状态为准（check() 会重置 temporarilyClosed，切集后靠它判断会反）。
     * 先写开关再重新 prepare——reloadForPlayback / startIfReady 都读 DanmuHelper.isOpen()。
     */
    public boolean toggle() {
        boolean next = !DanmuHelper.isOpen();
        DanmuHelper.setOpen(next);
        temporarilyClosed = !next;
        if (next) {
            reloadForPlayback();
            startIfReady();
        } else {
            close();
        }
        return next;
    }

    public void reloadForPlayback() {
        temporarilyClosed = false;
        loadSeq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        releaseView();
        pendingPrepare = !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen();
    }

    public void destroy() {
        reset();
        if (videoView != null) videoView.setDanmuSeekListener(null);
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void prepare(String danmu) {
        if (TextUtils.isEmpty(danmu)) return;
        pendingPrepare = false;
        int seq = loadSeq.incrementAndGet();
        startedSeq = -1;
        final int currentSeekGeneration = seekGeneration;
        LOG.i("echo-danmu load title: " + safeLog(danmuTitle) + ", episode: " + safeLog(danmuEpisode) + ", source: " + getSourceSummary(danmu));
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadExecutor();
        }
        final long initialPosition;
        if (pendingSeekPosition >= 0) {
            initialPosition = pendingSeekPosition;
        } else if (videoView == null) {
            initialPosition = 0;
        } else {
            long currentPosition = videoView.getCurrentPosition();
            initialPosition = currentPosition > 0 ? currentPosition : videoView.getPlaybackPosition();
        }
        LOG.i("echo-danmu parse start at: " + initialPosition);
        executor.execute(() -> {
            Parser currentParser = new Parser(danmu, () -> seq != loadSeq.get(), initialPosition);
            if (seq != loadSeq.get()) return;
            int danmuCount = currentParser.getDanmuCount();
            lastDanmakuCount = danmuCount;
            LOG.i("echo-danmu parsed count: " + danmuCount);
            if (danmuView == null) return;
            final Parser preparedParser = currentParser;
            danmuView.post(() -> {
                if (seq != loadSeq.get() || danmakuContext == null) return;
                try {
                    danmuView.release();
                    if (videoView != null) videoView.setDanmuView(danmuView);
                    if (danmuCount <= 0) {
                        LOG.e("echo-danmu empty after parse");
                        danmuView.setVisibility(View.GONE);
                        notifyLoadFailed(seq);
                        return;
                    }
                    danmuView.prepare(preparedParser, danmakuContext);
                    LoadCallback loaded = loadCallback;
                    if (loaded != null) loaded.onLoaded(danmuCount);
                    clearLoadCallback(seq);
                    danmuView.setVisibility(DanmuHelper.isOpen() ? View.VISIBLE : View.GONE);
                    startIfReady(seq);
                    danmuView.postDelayed(() -> startIfReady(seq), 300);
                    danmuView.postDelayed(() -> startIfReady(seq), 1000);
                    appendRemaining(preparedParser, seq, currentSeekGeneration);
                } catch (Throwable th) {
                    LOG.e("echo-danmu prepare error: " + th.getMessage());
                    danmuView.setVisibility(View.GONE);
                    notifyLoadFailed(seq);
                }
            });
        });
    }

    private void appendRemaining(Parser parser, int seq, int generation) {
        appendRemaining(parser, seq, generation, false);
    }

    private void appendRemaining(Parser parser, int seq, int generation, boolean seekFirstBatch) {
        if (seq != loadSeq.get() || generation != seekGeneration || !DanmuHelper.isOpen() || !parser.hasMoreDanmaku()) return;
        if (danmuView == null) return;
        if (!danmuView.isPrepared()) {
            danmuView.postDelayed(() -> appendRemaining(parser, seq, generation, seekFirstBatch), 100);
            return;
        }
        if (executor == null || executor.isShutdown()) return;
        executor.execute(() -> {
            if (seq != loadSeq.get() || generation != seekGeneration || !DanmuHelper.isOpen() || danmuView == null) return;
            List<BaseDanmaku> batch = parser.parseNextBatch();
            if (batch.isEmpty()) return;
            for (BaseDanmaku item : batch) {
                if (seq != loadSeq.get() || generation != seekGeneration || !DanmuHelper.isOpen() || danmuView == null) return;
                danmuView.addDanmaku(item);
            }
            LOG.i("echo-danmu appended count: " + batch.size());
            if (seq == loadSeq.get() && generation == seekGeneration && DanmuHelper.isOpen() && parser.hasMoreDanmaku()) {
                long delay = seekFirstBatch ? 1000 : 50;
                danmuView.postDelayed(() -> appendRemaining(parser, seq, generation), delay);
            }
        });
    }

    private void onDanmuSeek(long position) {
        long targetPosition = Math.max(0, position);
        // WS 实时弹幕只管"现在"，seek 后无需重载任何数据，也不能置 pendingPrepare
        if (liveMode) {
            pendingSeekPosition = targetPosition;
            return;
        }
        if (!DanmuHelper.isOpen() || TextUtils.isEmpty(danmuText)) return;

        // 弹幕已经加载好：seek 只需把引擎时钟对齐到新位置，绝不重新下载/解析。
        // 这里不能动 loadSeq / seekGeneration，否则会误杀仍在分批 push 的 appendRemaining
        // （那些已 addDanmaku 的条目还在引擎里，seekTo 后引擎按时间自行显示）。
        if (danmuView != null && danmuView.isPrepared()) {
            pendingSeekPosition = targetPosition;
            startedSeq = -1;
            danmuView.seekTo(targetPosition);
            if (!danmuView.isPaused()) danmuView.start(targetPosition);
            return;
        }

        // 尚未准备（首次加载 / 切集后还没 prepare 完）：才走延迟加载路径
        pendingSeekPosition = targetPosition;
        seekGeneration++;
        loadSeq.incrementAndGet();
        startedSeq = -1;
        pendingPrepare = true;
        if (danmuView != null) danmuView.setVisibility(View.GONE);
    }

    private void clearLoadCallback(int seq) {
        if (seq == loadSeq.get()) loadCallback = null;
    }

    private void notifyLoadFailed(int seq) {
        if (seq != loadSeq.get() || loadCallback == null) return;
        LoadCallback callback = loadCallback;
        loadCallback = null;
        callback.onFailed();
    }

    private void startIfReady(int seq) {
        if (seq != loadSeq.get()
                || seq == startedSeq
                || videoView == null
                || !videoView.isPlaying()
                || danmuView == null
                || !danmuView.isPrepared()
                || !DanmuHelper.isOpen()) {
            return;
        }
        long position = videoView.getCurrentPosition();
        if (position <= 0) position = Math.max(0, videoView.getPlaybackPosition());
        danmuView.setVisibility(View.VISIBLE);
        // 时钟只往前对：往回拽会把已经滚出屏幕的弹幕重新画到右边
        long engineTime = danmuView.getCurrentTime();
        if (engineTime > 0 && position - engineTime <= CLOCK_TOLERANCE_MS) {
            startedSeq = seq;
            return;
        }
        danmuView.seekTo(position);
        if (danmuView.isPaused()) danmuView.start(position);
        startedSeq = seq;
        LOG.i("echo-danmu start at: " + position);
    }

    private boolean isVideoReady() {
        if (videoView == null) return false;
        int state = videoView.getCurrentPlayState();
        return state == VideoView.STATE_PREPARED
                || state == VideoView.STATE_BUFFERED
                || state == VideoView.STATE_PLAYING;
    }

    private void releaseView() {
        if (danmuView == null) return;
        try {
            danmuView.release();
        } catch (Throwable ignored) {
        }
        danmuView.setVisibility(View.GONE);
    }

    private String getSourceSummary(String danmu) {
        if (TextUtils.isEmpty(danmu)) return "";
        if (danmu.startsWith("http") || danmu.startsWith("file")) return danmu;
        return "inline xml length=" + danmu.length();
    }

    private String safeLog(String text) {
        return TextUtils.isEmpty(text) ? "" : text;
    }
}

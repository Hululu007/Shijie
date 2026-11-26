package com.github.tvbox.osc.player.danmu;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;

import com.github.tvbox.osc.util.LOG;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;

/**
 * 逐帧弹幕的全部状态与逻辑：时钟、轨道、入场、预取、排布和绘制。
 *
 * 不是 View，也不绑定线程：由宿主（窗口内的 View 或独立渲染线程上的 Surface）在同一条线程上调用，
 * 宿主负责 vsync 回调和把画面送出去。所有方法都只能在宿主线程调用。
 */
final class FrameDanmakuEngine {

    interface Host {
        /** 下一个 vsync 再跑一帧 */
        void requestFrame();

        /** 过一段时间再醒（屏上暂时没弹幕时） */
        void wakeAfter(long delayMs);
    }

    static final long IDLE = -1L;
    static final long NEXT_VSYNC = 0L;

    /** 在播状态下位置这么久没动，认为在缓冲 */
    private static final long STALL_NS = 320_000_000L;
    private static final double FIXED_DURATION_MS = 3800d;
    /** 晚于出现时间这么多仍按原时间入场；再晚就从屏幕边缘进 */
    private static final double ON_TIME_MS = 120d;
    /** 卡太久时，过时太多的直接跳过 */
    private static final double MAX_LATE_MS = 1000d;
    /** 没有空轨道时最多等这么久 */
    private static final double MAX_WAIT_MS = 500d;
    /**
     * 特效弹幕要连着占两条轨道，密的时候很难一下排上：多等一会儿，并且优先排、可以预留轨道，
     * 否则「特效密度」设成多少，实际上屏的特效都会少得多。
     */
    private static final double MAX_WAIT_EFFECT_MS = 3000d;
    /** 等待队列满了以后，特效还能再多排这么多条 */
    private static final int EFFECT_EXTRA_WAITING = 32;
    private static final double PREFETCH_MS = 600d;
    private static final long PREFETCH_BUDGET_NS = 2_000_000L;
    /** 拖动后补画的弹幕上限，太密时只取最近的 */
    private static final int MAX_CATCH_UP = 1500;
    private static final int MAX_WAITING = 96;
    private static final int MAX_LIVE_QUEUE = 200;
    private static final int MAX_POOL = 256;
    private static final long STATS_WINDOW_NS = 5_000_000_000L;
    /** 拖动后短时间内，离目标太远的采样当作播放器还没切过去，不采用 */
    private static final long SEEK_GUARD_NS = 600_000_000L;

    private static final int PLACED = 0;
    private static final int NO_LANE = 1;
    private static final int EXPIRED = 2;

    private final FrameClock clock = new FrameClock();
    private final FrameLanes lanes = new FrameLanes();
    private final FrameEffectShare effectShare = new FrameEffectShare();
    private final FrameSpriteRecorder recorder;
    private final ArrayList<FrameSprite> active = new ArrayList<>(256);
    private final ArrayList<FrameSprite> waiting = new ArrayList<>(MAX_WAITING);
    private final ArrayDeque<FrameSprite> liveQueue = new ArrayDeque<>();
    private final ArrayDeque<FrameSprite> pool = new ArrayDeque<>();
    private final TextPaint overlayPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private Host host;
    private FrameConfig config;
    private FrameComments comments;
    private FrameSprite[] prepared;
    private int cursor;
    private boolean liveMode;
    private boolean visible = true;
    private int width;
    private int height;
    private boolean relayoutPending = true;
    private boolean lookPending;
    private boolean bitmapFallbackPending;
    private boolean dirty;
    private long frameNs;
    private double scrollDuration = 9000d;

    private long lastSamplePos = Long.MIN_VALUE;
    private long lastPosChangeNs;
    private long seekTarget;
    private long seekGuardUntilNs;
    /** 主线程读：起步阶段加密采样 */
    volatile boolean waitingForStart;
    /** 主线程读：当前弹幕时间 */
    volatile long publishedTimeMs;
    volatile float refreshRate = 60f;

    private boolean statsEnabled;
    private long statsStartNs;
    private long statsLastFrameNs;
    private double statsLastTime = Double.NaN;
    private int statsFrames;
    private int statsMissed;
    private int statsRepeats;
    private int statsResets;
    private long statsMaxGapNs;
    private long statsDrawNs;
    private int statsDraws;
    private String statsTag = "";

    FrameDanmakuEngine(float density, FrameConfig config) {
        recorder = new FrameSpriteRecorder(density);
        this.config = config;
    }

    void setHost(Host host, String tag) {
        this.host = host;
        this.statsTag = tag;
    }

    // ------------------------------------------------------------------ 状态输入

    void setStatsEnabled(boolean enabled) {
        statsEnabled = enabled;
        resetStats();
    }

    void setSize(int w, int h) {
        if (w == width && h == height) return;
        width = w;
        height = h;
        relayoutPending = true;
        requestFrame();
    }

    void setVisible(boolean value) {
        if (visible == value) return;
        visible = value;
        // 隐藏期间没有入场，重新显示时按当前时间补齐
        if (value) relayoutPending = true;
        dirty = true;
        requestFrame();
    }

    /** 换了画布（新 Surface 或换了宿主）：录好的内容作废，按当前时间重建 */
    void resetSurface() {
        relayoutPending = true;
        dirty = true;
        requestFrame();
    }

    void setConfig(FrameConfig next) {
        if (next == null) return;
        FrameConfig old = config;
        config = next;
        if (!next.sameLayout(old)) {
            relayoutPending = true;
        } else if (!next.sameLook(old)) {
            lookPending = true;
        } else {
            return;
        }
        requestFrame();
    }

    void setComments(FrameComments data) {
        clearContent();
        comments = data;
        prepared = new FrameSprite[data == null ? 0 : data.size];
        relayoutPending = true;
        requestFrame();
    }

    void setLiveMode() {
        clearContent();
        liveMode = true;
        relayoutPending = true;
        requestFrame();
    }

    void addLive(String text, int type, int color, float fontSize, int index) {
        if (!liveMode) return;
        if (liveQueue.size() >= MAX_LIVE_QUEUE) recycle(liveQueue.pollFirst());
        FrameSprite s = obtain();
        s.type = type;
        s.setText(text);
        s.color = color;
        s.rawSize = fontSize > 0 ? Math.min(fontSize, 96f) : 25f;
        s.index = index;
        s.time = Double.NaN;
        liveQueue.addLast(s);
        requestFrame();
    }

    void clearContent() {
        recycleAll(active);
        recycleAll(waiting);
        while (!liveQueue.isEmpty()) recycle(liveQueue.pollFirst());
        releasePrepared();
        comments = null;
        prepared = null;
        cursor = 0;
        liveMode = false;
        waitingForStart = false;
        dirty = true;
        requestFrame();
    }

    void release() {
        clearContent();
        pool.clear();
    }

    void onSeek(long positionMs, long ns) {
        clock.seek(positionMs, ns, false);
        lastSamplePos = positionMs;
        lastPosChangeNs = ns;
        seekTarget = positionMs;
        seekGuardUntilNs = ns + SEEK_GUARD_NS;
        publishedTimeMs = positionMs;
        relayoutPending = true;
        requestFrame();
    }

    void onPause(long ns) {
        clock.pause(ns);
        requestFrame();
    }

    void onSpeed(float speed, long ns) {
        clock.setSpeed(speed, ns);
        requestFrame();
    }

    /** 一次播放器采样；ns 是主线程读位置的时刻 */
    void onSample(long pos, boolean playing, float speed, long ns) {
        if (!hasContent()) return;
        if (ns < seekGuardUntilNs && Math.abs(pos - seekTarget) > FrameClock.DISCONTINUITY_MS) {
            waitingForStart = playing;
            return;
        }
        boolean moved = pos != lastSamplePos;
        if (moved) {
            lastSamplePos = pos;
            lastPosChangeNs = ns;
        }
        boolean advancing;
        if (!playing) {
            advancing = false;
        } else if (clock.isRunning()) {
            // 在播但位置停住了：缓冲中，时钟也停
            advancing = moved || ns - lastPosChangeNs < STALL_NS;
        } else {
            // 起步要等位置真的动起来，否则缓冲中的画面会先跑出去
            advancing = moved;
        }
        double before = clock.isRunning() ? clock.predict(ns) : Double.NaN;
        boolean jump = clock.onSample(pos, ns, advancing, speed);
        if (statsEnabled && !Double.isNaN(before) && Math.abs(pos - before) > 120d) {
            statsResets++;
            LOG.i(String.format(Locale.US, "frame-danmaku sync err=%.0fms speed=%.2f jump=%b",
                    pos - before, speed, jump));
        }
        if (jump) relayoutPending = true;
        waitingForStart = playing && !clock.isRunning();
        if (clock.isRunning() || jump) requestFrame();
    }

    // ------------------------------------------------------------------ 逐帧

    boolean hasContent() {
        return comments != null || liveMode;
    }

    /** 宿主每帧调用一次，返回下一次何时再来 */
    long frame(long ns) {
        if (!canRender()) return IDLE;
        frameNs = ns;
        double t = clock.frameTime(ns);
        publishedTimeMs = (long) t;
        if (statsEnabled) recordFrameStats(ns, t);
        if (bitmapFallbackPending) {
            bitmapFallbackPending = false;
            recorder.disableNodes();
            lookPending = true;
        }
        if (relayoutPending) {
            relayout(t);
        } else if (lookPending) {
            rerecordAll();
        }
        lookPending = false;
        admitLive(t);
        admitWaiting(t);
        admitComments(t);
        prefetch(t);
        layoutActive(t);
        dirty = true;
        return scheduleNext(t);
    }

    /** 自上次取过之后画面有没有变 */
    boolean consumeDirty() {
        boolean value = dirty;
        dirty = false;
        return value;
    }

    private boolean canRender() {
        return visible && width > 0 && height > 0 && config != null && hasContent();
    }

    private void requestFrame() {
        if (host != null) host.requestFrame();
    }

    private long scheduleNext(double t) {
        if (!clock.isRunning()) return IDLE;
        if (!active.isEmpty() || !waiting.isEmpty() || !liveQueue.isEmpty()) return NEXT_VSYNC;
        if (comments == null || cursor >= comments.size) return IDLE;
        double waitMs = (comments.time[cursor] - t) / Math.max(0.01d, clock.speed());
        if (waitMs <= 400d) return NEXT_VSYNC;
        return (long) (waitMs - 250d);
    }

    private void relayout(double t) {
        relayoutPending = false;
        effectShare.reset();
        recycleAll(active);
        recycleAll(waiting);
        releasePrepared();
        lanes.configure(width, height, recorder.baseLineHeight(config), config.margin, config.maxLines);
        double base = 3800d * width / 682d;
        if (base < 4000d) base = 4000d;
        if (base > 9000d) base = 9000d;
        scrollDuration = base * config.speedFactor;
        if (comments == null) return;
        double window = Math.max(scrollDuration, FIXED_DURATION_MS);
        int to = comments.upperBound(t);
        int from = Math.max(comments.lowerBound(t - window), to - MAX_CATCH_UP);
        for (int i = from; i < to; i++) {
            FrameSprite s = spriteFor(i);
            recorder.measure(s, config);
            if (place(s, comments.time[i], t) == PLACED && ensureRecorded(s)) {
                admit(s);
            } else {
                recycle(s);
            }
        }
        cursor = to;
    }

    /** 外观变了：屏上的原地重画，起点不变 */
    private void rerecordAll() {
        releasePrepared();
        for (int i = 0; i < active.size(); ) {
            FrameSprite s = active.get(i);
            recorder.measure(s, config);
            if (s.isScroll()) s.speed = (width + s.width) / scrollDuration;
            if (recorder.record(s, config)) {
                i++;
            } else {
                recycle(active.remove(i));
            }
        }
        for (FrameSprite s : waiting) {
            recorder.release(s);
            s.measured = false;
        }
    }

    private void admitLive(double t) {
        while (!liveQueue.isEmpty()) {
            FrameSprite s = liveQueue.pollFirst();
            if (Double.isNaN(s.time)) s.time = t;
            recorder.measure(s, config);
            int result = place(s, t, t);
            if (result == PLACED && ensureRecorded(s)) {
                admit(s);
            } else if (result == NO_LANE && canWait(s)) {
                waiting.add(s);
            } else {
                recycle(s);
            }
        }
    }

    /**
     * 等待队列：特效先排；最近上屏的特效占比低于「特效密度」时，把最快空出来的那组轨道预留给
     * 排在最前的特效（一次一组）。普通弹幕后排，避开预留的轨道。预留每帧重算，特效上屏或超时后自然释放。
     */
    private void admitWaiting(double t) {
        lanes.clearReservations();
        if (waiting.isEmpty()) return;
        for (int k = 0; k < waiting.size(); k++) {
            FrameSprite s = waiting.get(k);
            if (!s.measured) recorder.measure(s, config);
        }
        // 只有实际特效占比低于设置时才预留，一次只预留一组：特效够了就不再挤普通弹幕
        boolean behind = effectShare.behind(DanmuStyle.current().effectStep);
        boolean reservedOne = false;
        for (int pass = 0; pass < 2; pass++) {
            boolean effects = pass == 0;
            for (int k = 0; k < waiting.size(); ) {
                FrameSprite s = waiting.get(k);
                if ((s.effect != null) != effects) {
                    k++;
                    continue;
                }
                if (t - s.time > (effects ? MAX_WAIT_EFFECT_MS : MAX_WAIT_MS)) {
                    recycle(waiting.remove(k));
                    continue;
                }
                if (place(s, t, t) == PLACED) {
                    waiting.remove(k);
                    if (ensureRecorded(s)) admit(s);
                    else recycle(s);
                    continue;
                }
                if (effects && behind && !reservedOne && s.isScroll() && s.type != FrameComments.TYPE_REVERSE) {
                    int span = lanes.spanOf(s.height);
                    reservedOne = lanes.reserveSoonest((width + s.width) / scrollDuration, span, span) >= 0;
                }
                k++;
            }
        }
    }

    /** 上屏，并记进特效占比 */
    private void admit(FrameSprite s) {
        active.add(s);
        if (s.isScroll()) effectShare.onShown(s.effect != null);
    }

    private boolean canWait(FrameSprite s) {
        int size = waiting.size();
        return size < MAX_WAITING || (s.effect != null && size < MAX_WAITING + EFFECT_EXTRA_WAITING);
    }

    private void admitComments(double t) {
        FrameComments data = comments;
        if (data == null) return;
        int n = data.size;
        while (cursor < n && data.time[cursor] <= t) {
            int i = cursor++;
            double late = t - data.time[i];
            FrameSprite s = takePrepared(i);
            if (late > MAX_LATE_MS) {
                recycle(s);
                continue;
            }
            if (s == null) s = spriteFor(i);
            if (!s.measured) recorder.measure(s, config);
            boolean special = s.type == FrameComments.TYPE_SPECIAL;
            double start = special || late <= ON_TIME_MS ? data.time[i] : t;
            int result = place(s, start, t);
            if (result == PLACED && ensureRecorded(s)) {
                admit(s);
            } else if (result == NO_LANE && canWait(s)) {
                waiting.add(s);
            } else {
                recycle(s);
            }
        }
    }

    /** 下一小段要出现的弹幕提前测量录制，摊到空闲帧里，入场那一帧不再做重活 */
    private void prefetch(double t) {
        FrameComments data = comments;
        if (data == null || prepared == null) return;
        long deadline = System.nanoTime() + PREFETCH_BUDGET_NS;
        double limit = t + PREFETCH_MS * Math.max(1d, clock.speed());
        int n = data.size;
        for (int i = cursor; i < n && data.time[i] <= limit; i++) {
            if (prepared[i] != null) continue;
            FrameSprite s = spriteFor(i);
            recorder.measure(s, config);
            recorder.record(s, config);
            prepared[i] = s;
            if (System.nanoTime() > deadline) break;
        }
    }

    private int place(FrameSprite s, double start, double t) {
        double elapsed = t - start;
        int lane;
        if (s.isScroll()) {
            s.duration = scrollDuration;
            if (elapsed >= s.duration) return EXPIRED;
            s.speed = (width + s.width) / scrollDuration;
            s.span = lanes.spanOf(s.height);
            lane = lanes.placeScroll(s.type == FrameComments.TYPE_REVERSE, start, s.speed, s.width, s.span);
            if (lane < 0) return NO_LANE;
            s.y = lanes.topOf(lane, s.span, s.height);
        } else if (s.isFixed()) {
            s.duration = FIXED_DURATION_MS;
            if (elapsed >= s.duration) return EXPIRED;
            s.span = lanes.spanOf(s.height);
            boolean bottom = s.type == FrameComments.TYPE_BOTTOM;
            lane = lanes.placeFixed(bottom, start, s.duration, s.span);
            if (lane < 0) return NO_LANE;
            s.y = bottom ? lanes.bottomTopOf(lane, s.span, s.height) : lanes.topOf(lane, s.span, s.height);
        } else if (s.special != null) {
            s.duration = s.special.durationMs;
            if (elapsed >= s.duration) return EXPIRED;
            lane = 0;
        } else {
            return EXPIRED;
        }
        s.lane = lane;
        s.start = start;
        return PLACED;
    }

    private boolean ensureRecorded(FrameSprite s) {
        return s.recorded || recorder.record(s, config);
    }

    private void layoutActive(double t) {
        int write = 0;
        int n = active.size();
        for (int i = 0; i < n; i++) {
            FrameSprite s = active.get(i);
            double elapsed = t - s.start;
            boolean alive = elapsed < s.duration;
            if (alive) {
                switch (s.type) {
                    case FrameComments.TYPE_SCROLL:
                        s.x = (float) (width - s.speed * elapsed);
                        alive = s.x + s.width > 0f;
                        break;
                    case FrameComments.TYPE_REVERSE:
                        s.x = (float) (s.speed * elapsed - s.width);
                        alive = s.x < width;
                        break;
                    case FrameComments.TYPE_TOP:
                    case FrameComments.TYPE_BOTTOM:
                        s.x = (width - s.width) / 2f;
                        break;
                    default:
                        FrameSpecial sp = s.special;
                        if (sp == null) {
                            alive = false;
                            break;
                        }
                        float p = sp.moveAt(elapsed);
                        s.x = (sp.beginX + (sp.endX - sp.beginX) * p) * width;
                        s.y = (sp.beginY + (sp.endY - sp.beginY) * p) * height;
                        s.alpha = sp.alphaAt(elapsed);
                        s.rotation = sp.rotateZ;
                        break;
                }
            }
            if (alive) {
                if (write != i) active.set(write, s);
                write++;
            } else {
                recycle(s);
            }
        }
        for (int i = n - 1; i >= write; i--) active.remove(i);
    }

    /** 把当前帧画到 canvas 上；hardware 为 false 时（软件画布）改用位图录制 */
    void draw(Canvas canvas, boolean hardware) {
        int n = active.size();
        if (n == 0) return;
        boolean nodes = recorder.usesNodes();
        if (nodes && !hardware) {
            bitmapFallbackPending = true;
            requestFrame();
            return;
        }
        long drawStart = statsEnabled ? System.nanoTime() : 0L;
        long tick = frameNs / 1_000_000L;
        int alpha = config.alpha;
        for (int i = 0; i < n; i++) {
            FrameSprite s = active.get(i);
            if (!s.recorded || s.alpha <= 0f) continue;
            if (nodes ? s.node == null : s.bitmap == null) continue;
            int save = canvas.save();
            canvas.translate(s.x - s.pad, s.y - s.pad);
            if (s.rotation != 0f) canvas.rotate(s.rotation, s.pad, s.pad);
            if (s.effect != null) {
                float pulse = s.effect.pulseScale(tick);
                if (pulse != 1f) canvas.scale(pulse, pulse, s.pad + s.width / 2f, s.pad + s.height / 2f);
            }
            if (nodes) {
                FrameSpriteRecorder.drawNode(canvas, s.node, s.alpha);
            } else {
                bitmapPaint.setAlpha(Math.round(255f * s.alpha));
                canvas.drawBitmap(s.bitmap, 0f, 0f, bitmapPaint);
            }
            if (s.effect != null) {
                canvas.translate(s.pad, s.pad);
                overlayPaint.setShader(null);
                overlayPaint.setStyle(Paint.Style.FILL);
                overlayPaint.setTextAlign(Paint.Align.LEFT);
                overlayPaint.setFakeBoldText(false);
                s.effect.drawOverlay(canvas, overlayPaint, s.layout, 0f, 0f, s.width, s.height,
                        tick, s.index, alpha, s.overlay);
                overlayPaint.setShader(null);
            }
            canvas.restoreToCount(save);
        }
        if (statsEnabled) {
            statsDrawNs += System.nanoTime() - drawStart;
            statsDraws++;
        }
    }

    // ------------------------------------------------------------------ 精灵池

    private FrameSprite spriteFor(int i) {
        FrameComments data = comments;
        FrameSprite s = obtain();
        s.storeIndex = i;
        s.type = data.type[i];
        s.setText(data.text[i]);
        s.color = data.color[i];
        s.rawSize = data.fontSize[i];
        s.index = data.index[i];
        s.special = data.special[i];
        s.time = data.time[i];
        return s;
    }

    private FrameSprite takePrepared(int i) {
        if (prepared == null || i < 0 || i >= prepared.length) return null;
        FrameSprite s = prepared[i];
        prepared[i] = null;
        return s;
    }

    private void releasePrepared() {
        if (prepared == null) return;
        for (int i = 0; i < prepared.length; i++) {
            if (prepared[i] != null) {
                recycle(prepared[i]);
                prepared[i] = null;
            }
        }
    }

    private FrameSprite obtain() {
        FrameSprite s = pool.pollFirst();
        return s != null ? s : new FrameSprite();
    }

    private void recycle(FrameSprite s) {
        if (s == null) return;
        recorder.release(s);
        s.storeIndex = -1;
        s.text = null;
        s.lines = null;
        s.special = null;
        s.measured = false;
        s.effect = null;
        s.layout = null;
        s.overlay = null;
        s.lane = -1;
        s.span = 1;
        s.alpha = 1f;
        s.rotation = 0f;
        if (pool.size() < MAX_POOL) pool.addFirst(s);
    }

    private void recycleAll(ArrayList<FrameSprite> list) {
        for (int i = 0; i < list.size(); i++) recycle(list.get(i));
        list.clear();
    }

    // ------------------------------------------------------------------ 帧节奏统计

    private void resetStats() {
        statsStartNs = 0L;
        statsLastFrameNs = 0L;
        statsLastTime = Double.NaN;
        statsFrames = statsMissed = statsRepeats = statsDraws = statsResets = 0;
        statsMaxGapNs = statsDrawNs = 0L;
    }

    private void recordFrameStats(long ns, double t) {
        if (statsStartNs == 0L) statsStartNs = ns;
        long period = (long) (1e9 / Math.max(1f, refreshRate));
        if (statsLastFrameNs != 0L && clock.isRunning() && !active.isEmpty()) {
            long gap = ns - statsLastFrameNs;
            statsFrames++;
            statsMaxGapNs = Math.max(statsMaxGapNs, gap);
            long missed = Math.round((double) gap / period) - 1;
            if (missed > 0) statsMissed += (int) missed;
            if (!Double.isNaN(statsLastTime) && t <= statsLastTime) statsRepeats++;
        }
        statsLastFrameNs = ns;
        statsLastTime = t;
        if (ns - statsStartNs >= STATS_WINDOW_NS) {
            if (statsFrames > 0) {
                LOG.i(String.format(Locale.US,
                        "frame-danmaku[%s] %.0fHz frames=%d missed=%d (%.2f%%) repeat=%d sync=%d maxGap=%.1fms draw=%.2fms active=%d",
                        statsTag, 1e9 / period, statsFrames, statsMissed,
                        statsMissed * 100f / (statsFrames + statsMissed), statsRepeats, statsResets,
                        statsMaxGapNs / 1e6, statsDraws == 0 ? 0d : statsDrawNs / 1e6 / statsDraws, active.size()));
            }
            resetStats();
            statsStartNs = ns;
        }
    }
}

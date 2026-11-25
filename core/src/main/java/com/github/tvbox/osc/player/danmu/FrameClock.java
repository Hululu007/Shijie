package com.github.tvbox.osc.player.danmu;

/**
 * 逐帧引擎的弹幕时钟。
 *
 * 时间按「锚点位置 + 经过时间 × 倍速 × 微调」连续推算，全程用 double，不取整也没有最小步长；
 * 帧时刻由 Choreographer 给出，和屏幕刷新对齐。播放器位置只当采样用：小误差在两秒内用
 * 不超过 ±5% 的速率慢慢吃掉，大误差（拖动、卡顿恢复）才直接对齐。
 *
 * 只在主线程使用。
 */
final class FrameClock {
    /** 误差超过这个值不再慢慢追，直接对齐 */
    private static final double HARD_RESET_MS = 450d;
    /** 误差超过这个值当成跳变：屏上弹幕要按新时间重排 */
    static final double DISCONTINUITY_MS = 1500d;
    private static final double TRIM_LIMIT = 0.05d;
    private static final double TRIM_HORIZON_MS = 2000d;
    /** 位置采样本身的抖动，小于它不微调 */
    private static final double DEADBAND_MS = 12d;

    private boolean running;
    private double anchorPos;
    private long anchorNs;
    private double speed = 1d;
    private double trim = 1d;
    /** 上一帧输出的时间；画面上的时间只往前走，显式拖动除外 */
    private double lastOut = Double.NaN;

    boolean isRunning() {
        return running;
    }

    double speed() {
        return speed;
    }

    /** 不带单调保护的推算值，给采样比较用 */
    double predict(long ns) {
        if (!running) return anchorPos;
        return anchorPos + (ns - anchorNs) / 1e6d * speed * trim;
    }

    /** 某一帧应显示的时间（毫秒） */
    double frameTime(long frameNs) {
        double t = predict(frameNs);
        if (!Double.isNaN(lastOut) && t < lastOut) t = lastOut;
        lastOut = t;
        return t;
    }

    /** 最近一帧显示的时间；还没出过帧时取锚点 */
    double lastFrameTime() {
        return Double.isNaN(lastOut) ? anchorPos : lastOut;
    }

    /** 显式拖动：直接对到新位置，允许往回走 */
    void seek(double pos, long ns, boolean keepRunning) {
        anchorPos = pos;
        anchorNs = ns;
        trim = 1d;
        lastOut = Double.NaN;
        running = keepRunning;
    }

    void pause(long ns) {
        if (!running) return;
        anchorPos = predict(ns);
        anchorNs = ns;
        trim = 1d;
        running = false;
    }

    void setSpeed(double value, long ns) {
        double next = value > 0.01d ? value : 1d;
        if (next == speed) return;
        if (running) {
            anchorPos = predict(ns);
            anchorNs = ns;
        }
        speed = next;
    }

    /**
     * 用一次播放器位置采样校正时钟。
     *
     * @param advancing 播放器真的在往前走（在播且位置有变化）
     * @return 是否发生了需要重排屏上弹幕的跳变
     */
    boolean onSample(double pos, long ns, boolean advancing, double newSpeed) {
        setSpeed(newSpeed, ns);
        if (!advancing) {
            if (!running) {
                // 暂停中：位置只在差得多时才挪，避免停住的画面被采样噪声推来推去
                double gap = pos - anchorPos;
                if (Math.abs(gap) > HARD_RESET_MS) {
                    anchorPos = pos;
                    anchorNs = ns;
                    lastOut = Double.NaN;
                    return Math.abs(gap) > DISCONTINUITY_MS;
                }
                return false;
            }
            double gap = pos - predict(ns);
            anchorPos = pos;
            anchorNs = ns;
            trim = 1d;
            running = false;
            if (Math.abs(gap) > DISCONTINUITY_MS) {
                lastOut = Double.NaN;
                return true;
            }
            return false;
        }
        if (!running) {
            double gap = pos - lastFrameTime();
            anchorPos = pos;
            anchorNs = ns;
            trim = 1d;
            running = true;
            if (Math.abs(gap) > DISCONTINUITY_MS) {
                lastOut = Double.NaN;
                return true;
            }
            return false;
        }
        double predicted = predict(ns);
        double err = pos - predicted;
        if (Math.abs(err) > HARD_RESET_MS) {
            anchorPos = pos;
            anchorNs = ns;
            trim = 1d;
            // 往回差得多时放开单调保护，否则画面会停住等时钟追上
            if (err < 0) lastOut = Double.NaN;
            return Math.abs(err) > DISCONTINUITY_MS;
        }
        anchorPos = predicted;
        anchorNs = ns;
        if (Math.abs(err) < DEADBAND_MS) {
            trim = 1d;
        } else {
            double t = err / TRIM_HORIZON_MS;
            if (t > TRIM_LIMIT) t = TRIM_LIMIT;
            if (t < -TRIM_LIMIT) t = -TRIM_LIMIT;
            trim = 1d + t;
        }
        return false;
    }
}

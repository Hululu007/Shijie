package com.github.tvbox.osc.player.danmu;

/**
 * 轨道分配。滚动弹幕按匀速运动在时间维度上直接判定，只看每条轨道上最后一条：
 *
 * 1. 尾部让开：新弹幕入场时，前一条的尾巴已经完全进屏并留出间距；
 * 2. 不追尾：前一条完全离屏的那一刻，新弹幕的头还没到它的尾巴位置（即还在屏内）。
 *
 * 两条都是匀速直线，检查区间两端就够了。顶部、底部弹幕按显示时长占用轨道。
 */
final class FrameLanes {
    private float width;
    private float height;
    private float laneHeight;
    private float stride;
    private float gap;
    private int count;

    private final Lane[] scroll = newLanes();
    private final Lane[] reverse = newLanes();
    private final double[] topBusy = new double[MAX_LANES];
    private final double[] bottomBusy = new double[MAX_LANES];

    static final int MAX_LANES = 64;

    private static final class Lane {
        boolean used;
        double start;
        double speed;
        float width;
    }

    private static Lane[] newLanes() {
        Lane[] lanes = new Lane[MAX_LANES];
        for (int i = 0; i < MAX_LANES; i++) lanes[i] = new Lane();
        return lanes;
    }

    void configure(float width, float height, float laneHeight, float margin, int maxLines) {
        this.width = width;
        this.height = height;
        this.laneHeight = Math.max(1f, laneHeight);
        this.stride = this.laneHeight + margin;
        this.gap = this.laneHeight * 0.3f;
        int fit = (int) Math.floor((height + margin) / stride);
        count = Math.max(1, Math.min(Math.min(maxLines, fit), MAX_LANES));
        reset();
    }

    void reset() {
        for (int i = 0; i < MAX_LANES; i++) {
            scroll[i].used = false;
            reverse[i].used = false;
            topBusy[i] = Double.NEGATIVE_INFINITY;
            bottomBusy[i] = Double.NEGATIVE_INFINITY;
        }
    }

    int count() {
        return count;
    }

    /** 一条弹幕占几条轨道：特效底板、大字号会比一行高 */
    int spanOf(float itemHeight) {
        int span = (int) Math.ceil((itemHeight - laneHeight * 0.05f) / stride);
        return Math.max(1, Math.min(span, count));
    }

    /** 占用的轨道区间内居中 */
    float topOf(int lane, int span, float itemHeight) {
        float box = span * stride - (stride - laneHeight);
        return lane * stride + (box - itemHeight) / 2f;
    }

    float bottomTopOf(int lane, int span, float itemHeight) {
        float box = span * stride - (stride - laneHeight);
        float boxTop = height - lane * stride - box;
        return boxTop + (box - itemHeight) / 2f;
    }

    /** 找能放下的第一组轨道并占用，放不下返回 -1 */
    int placeScroll(boolean reverseDirection, double start, double speed, float itemWidth, int span) {
        Lane[] lanes = reverseDirection ? reverse : scroll;
        for (int first = 0; first + span <= count; first++) {
            boolean ok = true;
            for (int k = first; k < first + span; k++) {
                if (!scrollFits(lanes[k], start, speed)) {
                    ok = false;
                    first = k; // 下一轮从 k + 1 开始
                    break;
                }
            }
            if (ok) {
                for (int k = first; k < first + span; k++) {
                    Lane lane = lanes[k];
                    lane.used = true;
                    lane.start = start;
                    lane.speed = speed;
                    lane.width = itemWidth;
                }
                return first;
            }
        }
        return -1;
    }

    private boolean scrollFits(Lane prev, double start, double speed) {
        if (!prev.used) return true;
        double elapsed = start - prev.start;
        if (elapsed < 0) return false;
        // 前一条尾巴到右边缘的距离
        if (prev.speed * elapsed < prev.width + gap) return false;
        // 前一条完全离屏的时刻，新弹幕走过的距离不能超过屏宽
        double prevExit = prev.start + (width + prev.width) / prev.speed;
        return (prevExit - start) * speed <= width;
    }

    int placeFixed(boolean bottom, double start, double duration, int span) {
        double[] busy = bottom ? bottomBusy : topBusy;
        for (int first = 0; first + span <= count; first++) {
            boolean ok = true;
            for (int k = first; k < first + span; k++) {
                if (busy[k] > start) {
                    ok = false;
                    first = k;
                    break;
                }
            }
            if (ok) {
                for (int k = first; k < first + span; k++) busy[k] = start + duration;
                return first;
            }
        }
        return -1;
    }
}

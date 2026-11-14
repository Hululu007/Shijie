package com.github.tvbox.osc.player.danmu;

import com.github.tvbox.osc.util.DanmuHelper;

import master.flame.danmaku.danmaku.model.BaseDanmaku;

/**
 * 按条数决定哪一条弹幕带皮肤：每 step 条普通滚动弹幕挑出一条，比例和弹幕密度同步，
 * 不按时间计时，弹幕稀的时候不会凭空多出特效。种子只取 index + 文本，重载/拖动进度后结果不变。
 */
public final class DanmuEffectPlanner {

    private DanmuEffectPlanner() {
    }

    static boolean enabled() {
        return DanmuHelper.isEffectEnabled();
    }

    static DanmuEffect decide(BaseDanmaku danmaku) {
        if (danmaku == null || danmaku.lines != null) return null;
        if (danmaku.getType() != BaseDanmaku.TYPE_SCROLL_RL) return null;
        if (!DanmuHelper.isEffectEnabled()) return null;
        if (danmaku.text == null || danmaku.text.length() == 0) return null;
        int step = DanmuHelper.getEffectStep();
        if (step < 2) return null;
        int seed = DanmuStyle.seedOf(danmaku.index, danmaku.text);
        if (seed % step != 0) return null;
        return pick(seed);
    }

    /** 各皮肤的权重：爱心、臻彩、樱花出现得多一些，糖果和剑匣留作惊喜 */
    private static DanmuEffect pick(int seed) {
        int total = 0;
        int heart = DanmuHelper.effectHeart() ? 22 : 0;
        int aurora = DanmuHelper.effectAurora() ? 18 : 0;
        int blossom = DanmuHelper.effectBlossom() ? 16 : 0;
        int badge = DanmuHelper.effectBadge() ? 15 : 0;
        int candy = DanmuHelper.effectCandy() ? 9 : 0;
        int sword = DanmuHelper.effectSword() ? 8 : 0;
        total = heart + aurora + blossom + badge + candy + sword;
        if (total <= 0) return null;
        int value = (seed >>> 7) % total;
        if ((value -= heart) < 0) return DanmuEffect.HEART;
        if ((value -= aurora) < 0) return DanmuEffect.AURORA;
        if ((value -= blossom) < 0) return DanmuEffect.BLOSSOM;
        if ((value -= badge) < 0) return DanmuEffect.BADGE;
        if ((value -= candy) < 0) return DanmuEffect.CANDY;
        return DanmuEffect.SWORD;
    }
}

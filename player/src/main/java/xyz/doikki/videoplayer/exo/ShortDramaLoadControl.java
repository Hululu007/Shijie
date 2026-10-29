package xyz.doikki.videoplayer.exo;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.Timeline;
import com.google.android.exoplayer2.source.MediaPeriodId;
import com.google.android.exoplayer2.upstream.DefaultAllocator;
import com.google.android.exoplayer2.util.Util;

/** A per-player buffer budget that can promote a paused short-drama preload in place. */
public final class ShortDramaLoadControl extends DefaultLoadControl {
    public static final int ACTIVE_TARGET_BYTES = 16 * 1024 * 1024;
    public static final int PRELOAD_TARGET_BYTES = 4 * 1024 * 1024;
    public static final long PRELOAD_DURATION_US = 2_000_000L;

    // Read on ExoPlayer's playback thread and updated by its application thread.
    private volatile boolean preloadMode = true;

    public ShortDramaLoadControl() {
        super(new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
                5_000, 15_000, 800, 1_800, ACTIVE_TARGET_BYTES, false, 0, false);
    }

    /** Limits subsequent loading; already buffered samples remain available for promotion. */
    public void setPreloadMode(boolean preloadMode) {
        this.preloadMode = preloadMode;
    }

    @Override
    public boolean shouldContinueLoading(long playbackPositionUs, long bufferedDurationUs, float playbackSpeed) {
        if (!preloadMode) {
            return super.shouldContinueLoading(playbackPositionUs, bufferedDurationUs, playbackSpeed);
        }
        // Segment boundaries may overshoot these targets; this stops scheduling more data.
        return Util.getPlayoutDurationForMediaDuration(bufferedDurationUs, playbackSpeed) < PRELOAD_DURATION_US
                && getAllocator().getTotalBytesAllocated() < PRELOAD_TARGET_BYTES;
    }

    @Override
    public boolean shouldStartPlayback(Timeline timeline, MediaPeriodId mediaPeriodId,
            long bufferedDurationUs, float playbackSpeed, boolean rebuffering, long targetLiveOffsetUs) {
        if (preloadMode && getAllocator().getTotalBytesAllocated() >= PRELOAD_TARGET_BYTES) {
            // A high-bitrate item can hit the preload byte budget before 800ms of media.
            return bufferedDurationUs > 0;
        }
        return super.shouldStartPlayback(timeline, mediaPeriodId, bufferedDurationUs,
                playbackSpeed, rebuffering, targetLiveOffsetUs);
    }
}

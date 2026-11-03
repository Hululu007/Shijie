package xyz.doikki.videoplayer.exo;

import android.util.Log;
import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.PlaybackException;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import java.util.LinkedHashMap;
import java.util.Map;

/** Playback evidence without logging source URLs, cookies or request headers. */
public final class MobilePlaybackDiagnostics implements AnalyticsListener {
    private String videoDecoder = "等待初始化";
    private String audioDecoder = "等待初始化";
    private String error = "";
    private String recovery = "";
    private int droppedFrames;
    @Nullable private Format videoFormat;

    public void reset() {
        videoDecoder = audioDecoder = "等待初始化";
        error = recovery = "";
        droppedFrames = 0;
        videoFormat = null;
    }

    @Override
    public void onVideoDecoderInitialized(EventTime time, String name, long at, long duration) {
        videoDecoder = name;
        Log.i("Koreplay-decoder", "video=" + name);
    }

    @Override
    public void onAudioDecoderInitialized(EventTime time, String name, long at, long duration) {
        audioDecoder = name;
        Log.i("Koreplay-decoder", "audio=" + name);
    }

    @Override
    public void onVideoInputFormatChanged(EventTime time, Format format, @Nullable DecoderReuseEvaluation reuse) {
        videoFormat = format;
        Log.i("Koreplay-decoder", "videoFormat=" + Format.toLogString(format));
    }

    @Override
    public void onDroppedVideoFrames(EventTime time, int count, long elapsed) {
        droppedFrames += count;
    }

    @Override
    public void onPlayerError(EventTime time, PlaybackException failure) {
        error = failure.getErrorCodeName();
    }

    public void onSoftwareRecovery() {
        recovery = "视频解码失败后已尝试 FFmpeg";
        Log.i("Koreplay-decoder", "recovery=ffmpeg-video");
    }

    @Nullable public Format getVideoFormat() { return videoFormat; }

    public Map<String, String> snapshot() {
        Map<String, String> info = new LinkedHashMap<>();
        info.put("播放内核", "Media3 1.11.1 / FongMi 3c2cbe8 / Koreplay 1");
        info.put("视频解码器", videoDecoder);
        info.put("音频解码器", audioDecoder);
        if (videoFormat != null) {
            info.put("视频编码", String.valueOf(videoFormat.sampleMimeType));
            if (videoFormat.codecs != null) info.put("编码配置", videoFormat.codecs);
            if (videoFormat.colorInfo != null) info.put("色彩信息", videoFormat.colorInfo.toString());
        }
        info.put("视频丢帧", String.valueOf(droppedFrames));
        if (!recovery.isEmpty()) info.put("解码恢复", recovery);
        if (!error.isEmpty()) info.put("最近错误", error);
        return info;
    }
}

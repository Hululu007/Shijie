package xyz.doikki.videoplayer.exo;

import android.content.Context;
import androidx.media3.common.C;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

/** Independent audio/video preferences; automatic mode retains both renderers. */
public final class MobileDecodeTrackSelector extends DefaultTrackSelector {
    public static final int AUTO = 0;
    public static final int PLATFORM = 1;
    public static final int SOFTWARE = 2;

    private int audioMode;
    private int videoMode;

    public MobileDecodeTrackSelector(Context context) {
        super(context);
    }

    public void setDecodeModes(int audioMode, int videoMode) {
        if (this.audioMode == audioMode && this.videoMode == videoMode) return;
        this.audioMode = audioMode;
        this.videoMode = videoMode;
        // Keep manual track choices when the same group moves to another renderer.
        Parameters.Builder builder = buildUponParameters();
        MappedTrackInfo mapped = getCurrentMappedTrackInfo();
        if (mapped != null) {
            for (int i = 0; i < mapped.getRendererCount(); i++) {
                TrackGroupArray groups = mapped.getTrackGroups(i);
                SelectionOverride legacy = getParameters().getSelectionOverride(i, groups);
                if (legacy != null && legacy.groupIndex < groups.length) {
                    java.util.List<Integer> tracks = new java.util.ArrayList<>();
                    for (int track : legacy.tracks) tracks.add(track);
                    builder.setOverrideForType(new TrackSelectionOverride(groups.get(legacy.groupIndex), tracks));
                }
            }
        }
        setParameters(builder.clearSelectionOverrides());
        invalidate(null);
    }

    @Override
    protected boolean isRendererAllowed(RendererCapabilities renderer, TrackGroup group) {
        int mode = group.type == C.TRACK_TYPE_VIDEO ? videoMode : audioMode;
        if (group.type != C.TRACK_TYPE_VIDEO && group.type != C.TRACK_TYPE_AUDIO) return true;
        boolean ffmpeg = isFfmpeg(renderer);
        if (mode == PLATFORM) return !ffmpeg;
        // Audio's existing FFmpeg option is a preference, retaining platform fallback.
        return group.type != C.TRACK_TYPE_VIDEO || mode != SOFTWARE || ffmpeg;
    }

    @Override
    protected boolean isPreferredRenderer(RendererCapabilities renderer, TrackGroup group, int support) {
        if (group.type != C.TRACK_TYPE_AUDIO && group.type != C.TRACK_TYPE_VIDEO) return false;
        if (renderer.getTrackType() != group.type || support != C.FORMAT_HANDLED) return false;
        int mode = group.type == C.TRACK_TYPE_VIDEO ? videoMode : audioMode;
        return mode == SOFTWARE ? isFfmpeg(renderer) : !isFfmpeg(renderer);
    }

    private static boolean isFfmpeg(RendererCapabilities renderer) {
        return renderer.getName().startsWith("Ffmpeg");
    }

    public boolean prefersRenderer(String name, int type) {
        return name.startsWith("Ffmpeg") == ((type == C.TRACK_TYPE_VIDEO ? videoMode : audioMode) == SOFTWARE);
    }

    public boolean allowsRenderer(String name, int type) {
        int mode = type == C.TRACK_TYPE_VIDEO ? videoMode : audioMode;
        if (mode == PLATFORM) return !name.startsWith("Ffmpeg");
        return type != C.TRACK_TYPE_VIDEO || mode != SOFTWARE || name.startsWith("Ffmpeg");
    }
}

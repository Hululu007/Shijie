package xyz.doikki.videoplayer.exo;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import androidx.media3.common.C;
import androidx.media3.common.FileTypes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Format;
import androidx.media3.exoplayer.source.iso.IsoMediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.text.SubtitleExtractor;
import androidx.media3.extractor.text.pgs.PgsParser;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.rtmp.RtmpDataSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.cache.Cache;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import okhttp3.OkHttpClient;

public final class ExoMediaSourceHelper {
    public static final String HEADER_FORMAT = "TVBox-Format";
    private static final int TYPE_UNKNOWN = -1;
    static final int TYPE_ISO = 100;

    private static volatile ExoMediaSourceHelper sInstance;

    private final Context mAppContext;
    private Cache mCache;
    private OkHttpClient mClient;

    private ExoMediaSourceHelper(Context context) {
        mAppContext = context.getApplicationContext();
    }

    public static ExoMediaSourceHelper getInstance(Context context) {
        if (sInstance == null) {
            synchronized (ExoMediaSourceHelper.class) {
                if (sInstance == null) {
                    sInstance = new ExoMediaSourceHelper(context);
                }
            }
        }
        return sInstance;
    }

    public synchronized void setOkClient(OkHttpClient client) {
        mClient = client;
    }

    public MediaSource getMediaSource(String uri) {
        return getMediaSource(uri, null, false);
    }

    public MediaSource getMediaSource(String uri, Map<String, String> headers) {
        return getMediaSource(uri, headers, false);
    }

    public MediaSource getMediaSource(String uri, boolean isCache) {
        return getMediaSource(uri, null, isCache);
    }

    public MediaSource getMediaSource(String uri, Map<String, String> headers, boolean isCache) {
        return getMediaSource(uri, headers, isCache, inferContentType(uri, headers));
    }

    /** 供 L3 无缝衔播入队构建 MediaSource：自动接管预缓存键、mediaId 标识与外挂 PGS 字幕。 */
    public MediaSource getPreloadedMediaSource(
            String uri,
            Map<String, String> headers,
            @androidx.annotation.Nullable String preloadKey,
            @androidx.annotation.Nullable String mediaId,
            @androidx.annotation.Nullable String externalPgsUri) {
        Map<String, String> merged = headers == null ? new HashMap<>() : new HashMap<>(headers);
        if (preloadKey != null && !preloadKey.isEmpty()) {
            merged.put(NextEpisodeMediaCache.HEADER_CACHE_KEY, preloadKey);
        }
        MediaSource video = buildMediaSource(uri, merged, false, inferContentType(uri, merged), mediaId);
        if (externalPgsUri != null && !externalPgsUri.trim().isEmpty()) {
            video = withPgsSubtitle(video, externalPgsUri.trim(), merged);
        }
        return video;
    }

    public MediaSource getHlsMediaSource(String uri, Map<String, String> headers) {
        return getMediaSource(uri, headers, false, C.TYPE_HLS);
    }

    private MediaSource getMediaSource(String uri, Map<String, String> headers, boolean isCache, int contentType) {
        return buildMediaSource(uri, headers, isCache, contentType, null);
    }

    private MediaSource buildMediaSource(
            String uri,
            Map<String, String> headers,
            boolean isCache,
            int contentType,
            @androidx.annotation.Nullable String mediaId) {
        Uri contentUri = Uri.parse(uri);
        if ("rtmp".equals(contentUri.getScheme())) {
            return new ProgressiveMediaSource.Factory(new RtmpDataSource.Factory())
                    .createMediaSource(buildMediaItem(contentUri, mediaId, null, null));
        } else if ("rtsp".equals(contentUri.getScheme())) {
            return new RtspMediaSource.Factory().createMediaSource(buildMediaItem(contentUri, mediaId, null, null));
        }
        if ("https".equalsIgnoreCase(contentUri.getScheme()) && contentUri.getHost() != null
                && contentUri.getHost().toLowerCase(Locale.ROOT).endsWith(".media-imdb.com")) {
            String format = formatHint(headers);
            boolean offline = ImdbTrailerMediaCache.cacheOnly(contentUri, format);
            String key = contentType == C.TYPE_OTHER || offline ? ImdbTrailerMediaCache.keyFor(uri, format) : null;
            if (key != null) {
                return ImdbTrailerMediaCache.get(mAppContext).mediaSource(key, contentUri, getHttpDataSourceFactory(headers), offline);
            }
        }
        String preloadKey = preloadKeyHint(headers);
        boolean usePreloadCache = !isCache && contentType != TYPE_ISO
                && preloadKey != null && !preloadKey.isEmpty()
                && NextEpisodeMediaCache.get(mAppContext).hasCachedData(preloadKey);
        DataSource.Factory factory;
        if (usePreloadCache) {
            factory = NextEpisodeMediaCache.get(mAppContext)
                    .readOnlyCacheFactory(preloadKey, getDataSourceFactory(headers));
        } else if (isCache) {
            factory = getCacheDataSourceFactory(headers);
        } else {
            factory = getDataSourceFactory(headers);
        }
        String progressiveCacheKey = (usePreloadCache && contentType == C.TYPE_OTHER) ? preloadKey : null;
        MediaSource source;
        switch (contentType) {
            case TYPE_ISO:
                source = new IsoMediaSource.Factory(factory).createMediaSource(
                        buildMediaItem(contentUri, mediaId, MimeTypes.VIDEO_ISO, null));
                break;
            case C.TYPE_DASH:
                source = new DashMediaSource.Factory(factory)
                        .createMediaSource(buildMediaItem(contentUri, mediaId, null, null));
                break;
            case C.TYPE_HLS:
                source = new HlsMediaSource.Factory(factory)
                        .setLoadErrorHandlingPolicy(new HlsErrorHandlingPolicy())  // 设置自定义错误处理策略，跳过坏的切片
                        .createMediaSource(buildMediaItem(contentUri, mediaId, null, null));
                break;
            default:
            case C.TYPE_OTHER:
                source = new ProgressiveMediaSource.Factory(factory)
                        .createMediaSource(buildMediaItem(contentUri, mediaId, null, progressiveCacheKey));
                break;
        }
        return usePreloadCache
                ? NextEpisodeMediaCache.get(mAppContext).wrapMediaSource(preloadKey, source)
                : source;
    }

    private static MediaItem buildMediaItem(
            Uri uri,
            @androidx.annotation.Nullable String mediaId,
            @androidx.annotation.Nullable String mimeType,
            @androidx.annotation.Nullable String customCacheKey) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri);
        if (mediaId != null && !mediaId.isEmpty()) builder.setMediaId(mediaId);
        if (mimeType != null && !mimeType.isEmpty()) builder.setMimeType(mimeType);
        if (customCacheKey != null && !customCacheKey.isEmpty()) builder.setCustomCacheKey(customCacheKey);
        return builder.build();
    }

    @androidx.annotation.Nullable
    private static String preloadKeyHint(Map<String, String> headers) {
        if (headers != null) for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (NextEpisodeMediaCache.HEADER_CACHE_KEY.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    int inferContentType(String fileName, Map<String, String> headers) {
        int formatType = inferFormatContentType(headers);
        if (formatType != TYPE_UNKNOWN) {
            return formatType;
        }
        fileName = fileName.toLowerCase(Locale.ROOT);
        String path = Uri.parse(fileName).getPath();
        if (path != null && path.endsWith(".iso")) return TYPE_ISO;
        // A live directory is not a protocol. In particular, Douyu serves FLV under /live/.
        // Known container extensions take precedence over incidental query-string text.
        if (isProgressiveUri(fileName)) return C.TYPE_OTHER;
        // 有的爬虫把整份清单塞进 data: URL，只能按 mime 判
        if (fileName.startsWith("data:")) {
            return inferDataUriType(fileName);
        }
        if (fileName.contains(".mpd") || fileName.contains("type=mpd") || fileName.contains("type=dash") || fileName.contains("format=mpd") || fileName.contains("format=dash")) {
            return C.TYPE_DASH;
        } else if (isHlsUri(fileName)) {
            return C.TYPE_HLS;
        } else {
            return C.TYPE_OTHER;
        }
    }

    private int inferDataUriType(String uri) {
        int end = uri.indexOf(';');
        if (end < 0) end = uri.indexOf(',');
        if (end < 0) return C.TYPE_OTHER;
        String mime = uri.substring(5, end);
        if (mime.contains("dash")) return C.TYPE_DASH;
        if (mime.contains("mpegurl") || mime.contains("m3u")) return C.TYPE_HLS;
        return C.TYPE_OTHER;
    }

    private static String formatHint(Map<String, String> headers) {
        if (headers != null) for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (HEADER_FORMAT.equalsIgnoreCase(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private int inferFormatContentType(Map<String, String> headers) {
        String format = formatHint(headers);
        if (format == null) {
            return TYPE_UNKNOWN;
        }
        format = format.trim().toLowerCase(Locale.ROOT);
        if (format.equals("iso") || format.equals(MimeTypes.VIDEO_ISO)) return TYPE_ISO;
        if (format.equals("hls") || format.contains("mpegurl") || format.contains("m3u8")) {
            return C.TYPE_HLS;
        }
        if (format.equals("dash") || format.equals("mpd") || format.contains("dash+xml")) {
            return C.TYPE_DASH;
        }
        String mime = format.split(";", 2)[0].trim();
        if (FileTypes.inferFileTypeFromMimeType(mime) != FileTypes.UNKNOWN
                || isProgressiveUri("format." + format)
                || format.equals("matroska") || format.equals("mpegts")
                || format.equals("mpeg-ts") || format.equals("video/flv")) {
            return C.TYPE_OTHER;
        }
        return TYPE_UNKNOWN;
    }

    private boolean isHlsUri(String uri) {
        return uri.contains("m3u8") || uri.contains("type=hls") || uri.contains("format=hls");
    }

    private boolean isProgressiveUri(String uri) {
        Uri parsedUri = Uri.parse(uri);
        if (FileTypes.inferFileTypeFromUri(parsedUri) != FileTypes.UNKNOWN) return true;
        String path = parsedUri.getPath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".mov");
    }

    /** Only an unidentified HTTP endpoint may hide an HLS manifest behind a progressive URL. */
    boolean canRetryAsHls(String uri, Map<String, String> headers) {
        if (inferFormatContentType(headers) != TYPE_UNKNOWN || isProgressiveUri(uri)) return false;
        String scheme = Uri.parse(uri).getScheme();
        return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && inferContentType(uri, headers) == C.TYPE_OTHER;
    }

    private synchronized DataSource.Factory getCacheDataSourceFactory(Map<String, String> headers) {
        if (mCache == null) {
            mCache = newCache();
        }
        return new CacheDataSource.Factory()
                .setCache(mCache)
                .setUpstreamDataSourceFactory(getDataSourceFactory(headers))
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
    }

    private Cache newCache() {
        return new SimpleCache(
                new File(externalCacheDir(), "exo-video-cache"),//缓存目录
                new LeastRecentlyUsedCacheEvictor(512 * 1024 * 1024),//缓存大小，默认512M，使用LRU算法实现
                new StandaloneDatabaseProvider(mAppContext));
    }

    private File externalCacheDir()
    {
        File externalCacheDir = mAppContext.getExternalCacheDir();
        if (externalCacheDir == null){
            externalCacheDir = mAppContext.getCacheDir();
        }
        return externalCacheDir;
    }
    /**
     * Returns a new DataSource factory.
     *
     * @return A new DataSource factory.
     */
    private DataSource.Factory getDataSourceFactory(Map<String, String> headers) {
        return new androidx.media3.datasource.DefaultDataSource.Factory(mAppContext, getHttpDataSourceFactory(headers));
    }

    /** Shares connections across sources without sharing their request properties. */
    private synchronized OkHttpClient getOkClient() {
        if (mClient == null) mClient = new OkHttpClient.Builder().build();
        return mClient;
    }

    // A factory belongs to one MediaSource. Share connections, never mutable source headers.
    OkHttpDataSource.Factory getHttpDataSourceFactory(Map<String, String> headers) {
        OkHttpDataSource.Factory factory = new OkHttpDataSource.Factory(getOkClient());
        Map<String, String> requestHeaders = new HashMap<>();
        String userAgent = null;
        if (headers != null && headers.size() > 0) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (TextUtils.isEmpty(key) || TextUtils.isEmpty(value)) {
                    continue;
                }
                if (HEADER_FORMAT.equalsIgnoreCase(key)
                        || NextEpisodeMediaCache.HEADER_CACHE_KEY.equalsIgnoreCase(key)) {
                    continue;
                }
                if ("User-Agent".equalsIgnoreCase(key)) {
                    userAgent = value.trim();
                } else {
                    requestHeaders.put(key, value.trim());
                }
            }
        }
        factory.setUserAgent(userAgent);
        factory.setDefaultRequestProperties(requestHeaders);
        return factory;
    }

    public synchronized void setCache(Cache cache) {
        this.mCache = cache;
    }

    public MediaSource withPgsSubtitle(MediaSource video, String uri, Map<String, String> headers) {
        Format format = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_PGS)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).setLabel("外挂 PGS").build();
        MediaSource subtitle = new ProgressiveMediaSource.Factory(getDataSourceFactory(headers),
                () -> new Extractor[] { new SubtitleExtractor(new PgsParser(), format, MimeTypes.APPLICATION_PGS) })
                .createMediaSource(MediaItem.fromUri(uri));
        return new MergingMediaSource(video, subtitle);
    }
}

package com.github.catvod.net;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.SSL.SSLSocketFactoryCompat;
import com.orhanobut.hawk.Hawk;

import java.io.IOException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Response;

/**
 * TLS 策略：默认按系统 CA 校验证书和主机名；只有用户显式打开「允许不安全证书」才放行
 * 自签名 / 过期 / 主机名不匹配的证书。
 *
 * <p>原来是三处各自写死「信任所有证书」（{@code OkHttp}、{@code OkGoHelper}、弹幕 {@code Parser}），
 * 等于整个 App 的 HTTPS 都不设防：接口、Trakt 授权、插件下载都能被中间人截。统一收到这里之后，
 * 默认严格，放宽是用户的一步显式动作，而且放宽后会先记下是哪个域名触发的，好提示用户。
 *
 * <p>注意：信任策略是在建 {@link OkHttpClient} 时定下的，改开关只对之后新建的客户端生效，
 * 老的可视化通道（OKGo 那套）需要重启应用。
 */
public final class TlsPolicy {

    private static final String TAG = "TlsPolicy";

    /** 证书不受信任时的回调（只会每个域名报一次，避免刷屏） */
    public interface SslFailureListener {
        void onSslFailure(String host);
    }

    private static final Set<String> REPORTED = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile Boolean allowInsecure;
    private static volatile SSLSocketFactory insecureFactory;
    private static volatile SslFailureListener listener;

    private TlsPolicy() {
    }

    private static final X509TrustManager INSECURE_TRUST = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[]{};
        }
    };

    /** 用户是否允许不安全证书；默认 false */
    public static boolean allowInsecure() {
        Boolean cached = allowInsecure;
        if (cached != null) return cached;
        boolean value;
        try {
            value = Boolean.TRUE.equals(Hawk.get(HawkConfig.ALLOW_INSECURE_TLS, false));
        } catch (Throwable th) {
            value = false;
        }
        allowInsecure = value;
        return value;
    }

    /** 改开关：写偏好、清掉已建客户端，让下一次请求按新策略重建 */
    public static void setAllowInsecure(boolean allowed) {
        allowInsecure = allowed;
        try {
            Hawk.put(HawkConfig.ALLOW_INSECURE_TLS, allowed);
        } catch (Throwable ignored) {
        }
        REPORTED.clear();
        try {
            OkHttp.resetClient();
            com.github.tvbox.osc.player.danmu.Parser.resetHttpClient();
        } catch (Throwable th) {
            Log.w(TAG, "重置网络客户端失败", th);
        }
    }

    public static void setSslFailureListener(SslFailureListener value) {
        listener = value;
    }

    /**
     * 把策略套到客户端上。
     *
     * <p>严格模式什么都不做，交给 OkHttp / 平台的默认 CA 校验；只有开关打开时才换成「信任所有」。
     * 全局统一一套策略，不再按通道各写一份。
     */
    public static void apply(OkHttpClient.Builder builder) {
        if (builder == null) return;
        if (!allowInsecure()) return;
        try {
            SSLSocketFactory factory = insecureFactory;
            if (factory == null) {
                factory = new SSLSocketFactoryCompat(INSECURE_TRUST);
                insecureFactory = factory;
            }
            builder.sslSocketFactory(factory, INSECURE_TRUST);
            builder.hostnameVerifier((hostname, session) -> true);
        } catch (Throwable th) {
            Log.w(TAG, "应用不安全 TLS 策略失败", th);
        }
    }

    /** 挂一个只观察异常的拦截器：证书失败时记下域名并通知界面一次，请求照常抛给调用方 */
    public static void attach(OkHttpClient.Builder builder) {
        if (builder == null) return;
        builder.addInterceptor(new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                try {
                    return chain.proceed(chain.request());
                } catch (IOException e) {
                    report(chain.request().url().host(), e);
                    throw e;
                }
            }
        });
    }

    private static void report(final String host, Throwable error) {
        if (host == null || host.isEmpty()) return;
        if (allowInsecure()) return;
        if (!isSslFailure(error)) return;
        if (!REPORTED.add(host)) return;
        final SslFailureListener current = listener;
        if (current != null) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        current.onSslFailure(host);
                    } catch (Throwable th) {
                        Log.w(TAG, "证书失败提示回调异常", th);
                    }
                }
            });
        } else {
            Log.w(TAG, "证书不受信任：" + host + "（可在 设置 → 网络与安全 中允许不安全证书）");
        }
    }

    private static boolean isSslFailure(Throwable error) {
        Throwable cur = error;
        while (cur != null) {
            if (cur instanceof SSLException) return true;
            cur = cur.getCause();
        }
        return false;
    }
}

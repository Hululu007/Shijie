package com.github.tvbox.osc.server;

import static com.github.tvbox.osc.util.RegexUtils.getPattern;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.text.TextUtils;
import android.util.Base64;

import com.github.tvbox.osc.core.R;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.event.Actions;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.event.ServerEvent;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.LocalConfigSources;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.Proxy;
import com.google.gson.JsonArray;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import org.greenrobot.eventbus.EventBus;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import fi.iki.elonen.NanoHTTPD;

/**
 * @author pj567
 * @date :2021/1/5
 * @description:
 */
public class RemoteServer extends NanoHTTPD {
    private Context mContext;
    public static int serverPort = 9978;
    private boolean isStarted = false;
    private DataReceiver mDataReceiver;
    public static String m3u8Content;
    private static volatile int transferProgress;
    private static volatile String transferProgressName = "";
    private ArrayList<RequestProcess> getRequestList = new ArrayList<>();
    private ArrayList<RequestProcess> postRequestList = new ArrayList<>();

    /**
     * 局域网遥控开关：默认关闭，服务只绑 127.0.0.1，局域网里根本连不上。
     * 打开后绑定全部网卡，但除静态页面以外的所有接口都要求先输入 6 位配对码换一枚会话 cookie。
     */
    private static volatile boolean lanEnabled = false;
    private static final java.security.SecureRandom AUTH_RANDOM = new java.security.SecureRandom();
    private static volatile String pairingCode = "";
    private static volatile String sessionToken = "";
    private static final Object AUTH_LOCK = new Object();
    /** 每个 IP 的失败次数与封禁截止时间：{失败次数, 解封时间戳} */
    private static final HashMap<String, long[]> authFailures = new HashMap<>();
    private static final int AUTH_MAX_FAILS = 5;
    private static final long AUTH_LOCK_MS = 60_000L;
    /** 不校验配对码的静态资源：页面本身要能打开，配对框才有地方弹 */
    private static final java.util.HashSet<String> STATIC_PATHS = new java.util.HashSet<>(Arrays.asList(
            "/", "/index.html", "/style.css", "/ui.css", "/jquery.js", "/script.js", "/transfer.html", "/favicon.ico"));

    public RemoteServer(int port, Context context) {
        this("127.0.0.1", port, context);
    }

    public RemoteServer(String hostname, int port, Context context) {
        super(hostname, port);
        mContext = context;
        addGetRequestProcess();
        addPostRequestProcess();
    }

    public static void setLanEnabled(boolean enabled) {
        lanEnabled = enabled;
        if (enabled) refreshPairingCode();
    }

    public static boolean isLanEnabled() {
        return lanEnabled;
    }

    /** 当前配对码；没生成过就先生成一枚 */
    public static String getPairingCode() {
        if (pairingCode.isEmpty()) refreshPairingCode();
        return pairingCode;
    }

    /** 换一枚配对码，同时作废所有已配对会话 */
    public static void refreshPairingCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) code.append(AUTH_RANDOM.nextInt(10));
        pairingCode = code.toString();
        byte[] raw = new byte[16];
        AUTH_RANDOM.nextBytes(raw);
        StringBuilder token = new StringBuilder();
        for (byte b : raw) token.append(String.format(Locale.US, "%02x", b));
        sessionToken = token.toString();
        synchronized (AUTH_LOCK) {
            authFailures.clear();
        }
    }

    private static String remoteIp(IHTTPSession session) {
        try {
            String ip = session.getRemoteIpAddress();
            return ip == null ? "" : ip;
        } catch (Throwable th) {
            return "";
        }
    }

    private static boolean isLoopbackIp(String ip) {
        if (ip == null || ip.isEmpty()) return false;
        return "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip) || ip.startsWith("127.");
    }

    /** 本机自己发起的调用：宿主代理、弹幕、clan:// 文件、DNS 查询都走这条，不需要配对 */
    private boolean isLocalClient(IHTTPSession session) {
        return isLoopbackIp(remoteIp(session));
    }

    private boolean hasSessionCookie(IHTTPSession session) {
        Map<String, String> headers = session.getHeaders();
        if (headers == null) return false;
        String cookie = headers.get("cookie");
        if (cookie == null) return false;
        for (String part : cookie.split(";")) {
            String item = part.trim();
            int eq = item.indexOf('=');
            if (eq <= 0) continue;
            if ("free_lan".equals(item.substring(0, eq)) && sessionToken.equals(item.substring(eq + 1))) return true;
        }
        return false;
    }

    /** 配对：GET 用来问当前是否已授权，POST（code=6 位数字）用来换会话 cookie */
    private Response handleAuth(IHTTPSession session) {
        if (session.getMethod() == Method.GET) {
            boolean ok = isLocalClient(session) || hasSessionCookie(session);
            return createJSONResponse(ok ? Response.Status.OK : Response.Status.UNAUTHORIZED,
                    ok ? "{\"ok\":true}" : "{\"ok\":false,\"needPairing\":true}");
        }
        String ip = remoteIp(session);
        long now = System.currentTimeMillis();
        synchronized (AUTH_LOCK) {
            long[] state = authFailures.get(ip);
            if (state != null && state[1] > now) {
                long retry = (state[1] - now) / 1000 + 1;
                return createJSONResponse(Response.Status.FORBIDDEN,
                        "{\"ok\":false,\"retry\":" + retry + "}");
            }
        }
        Map<String, String> params = session.getParms();
        String code = params == null ? null : params.get("code");
        boolean ok = code != null && code.trim().equals(getPairingCode());
        if (!ok) {
            synchronized (AUTH_LOCK) {
                long[] state = authFailures.get(ip);
                if (state == null) state = new long[]{0, 0};
                state[0]++;
                if (state[0] >= AUTH_MAX_FAILS) {
                    state[1] = System.currentTimeMillis() + AUTH_LOCK_MS;
                    state[0] = 0;
                }
                authFailures.put(ip, state);
            }
            return createJSONResponse(Response.Status.UNAUTHORIZED, "{\"ok\":false}");
        }
        synchronized (AUTH_LOCK) {
            authFailures.remove(ip);
        }
        Response response = createJSONResponse(Response.Status.OK, "{\"ok\":true}");
        response.addHeader("Set-Cookie", "free_lan=" + sessionToken + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=604800");
        return response;
    }

    private void addGetRequestProcess() {
        getRequestList.add(new RawRequestProcess(this.mContext, "/", R.raw.index, NanoHTTPD.MIME_HTML));
        getRequestList.add(new RawRequestProcess(this.mContext, "/index.html", R.raw.index, NanoHTTPD.MIME_HTML));
        getRequestList.add(new RawRequestProcess(this.mContext, "/style.css", R.raw.style, "text/css"));
        getRequestList.add(new RawRequestProcess(this.mContext, "/ui.css", R.raw.ui, "text/css"));
        getRequestList.add(new RawRequestProcess(this.mContext, "/jquery.js", R.raw.jquery, "application/x-javascript"));
        getRequestList.add(new RawRequestProcess(this.mContext, "/script.js", R.raw.script, "application/x-javascript"));
        getRequestList.add(new RawRequestProcess(this.mContext, "/transfer.html", R.raw.transfer, NanoHTTPD.MIME_HTML));
        getRequestList.add(new RawRequestProcess(this.mContext, "/favicon.ico", R.drawable.app_icon, "image/x-icon"));
        getRequestList.add(new CacheRequestProcess());
    }

    private void addPostRequestProcess() {
        postRequestList.add(new InputRequestProcess(this));
        postRequestList.add(new CacheRequestProcess());
    }

    @Override
    public void start(int timeout, boolean daemon) throws IOException {
        isStarted = true;
        super.start(timeout, daemon);
        EventBus.getDefault().post(new ServerEvent(ServerEvent.SERVER_SUCCESS));
    }

    @Override
    public void stop() {
        super.stop();
        isStarted = false;
    }

    private Response getProxy(Object[] rs){
        try {
            if (rs == null || rs.length < 3) {
                LOG.e("echo-proxy error: empty proxy result");
                return NanoHTTPD.newFixedLengthResponse(Response.Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, "500");
            }
            if (rs[0] instanceof NanoHTTPD.Response) return (NanoHTTPD.Response) rs[0];
            int code = (int) rs[0];
            String mime = (String) rs[1];
            InputStream stream = rs[2] != null ? (InputStream) rs[2] : null;
            Response response = NanoHTTPD.newChunkedResponse(
                    Response.Status.lookup(code),
                    mime,
                    stream
            );
            // 添加头部信息
            if (rs.length >= 4 && rs[3] instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, String> mapHeader = (Map<String, String>) rs[3];
                if(!mapHeader.isEmpty()){
                    for (String key : mapHeader.keySet()) {
                        response.addHeader(key, mapHeader.get(key));
                    }
                }
            }
            return response;
        } catch (Throwable th) {
            LOG.e("echo-proxy error: " + th.getMessage());
            return NanoHTTPD.newFixedLengthResponse(Response.Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, "500");
        }
    }

    @Override
    public Response serve(IHTTPSession session) {
        EventBus.getDefault().post(new ServerEvent(ServerEvent.SERVER_CONNECTION));
        if (!session.getUri().isEmpty()) {
            String fileName = session.getUri();
            // NanoHTTPD already split the query before decoding the path. A decoded '?' can be a filename.
            // 本机服务加固（H-1）：敏感接口只接受本机/局域网原生客户端，拒绝 DNS rebinding 与网页跨站调用。
            if (isSensitiveRequest(fileName, session) && !isRequestTrusted(session)) {
                return createPlainTextResponse(Response.Status.FORBIDDEN, "403");
            }
            // 局域网遥控：本机调用直接放行；局域网请求必须先配对。开关关着时局域网一律 403。
            if (!isLocalClient(session)) {
                if (!lanEnabled) {
                    return createPlainTextResponse(Response.Status.FORBIDDEN, "403");
                }
                if (fileName.equals("/auth")) {
                    return handleAuth(session);
                }
                if (!STATIC_PATHS.contains(fileName) && !hasSessionCookie(session)) {
                    return createJSONResponse(Response.Status.UNAUTHORIZED, "{\"ok\":false,\"needPairing\":true}");
                }
            } else if (fileName.equals("/auth")) {
                return handleAuth(session);
            }
            if (session.getMethod() == Method.GET) {
                if (isProxyRequest(fileName, session.getParms())) {
                    return handleProxy(session);
                }
                for (RequestProcess process : getRequestList) {
                    if (process.isRequest(session, fileName)) {
                        return process.doResponse(session, fileName, session.getParms(), null);
                    }
                }
                if (fileName.equals("/transfer/files")) {
                    return transferFiles();
                }
                if (fileName.equals("/transfer/progress")) {
                    JsonObject progress = new JsonObject();
                    progress.addProperty("name", transferProgressName);
                    progress.addProperty("progress", transferProgress);
                    return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", progress.toString());
                }
                if (fileName.startsWith("/file/")) {
                    try {
                        String f = fileName.substring(6);
                        File rootDir = Environment.getExternalStorageDirectory();
                        String root = rootDir.getAbsolutePath();
                        // 路径边界校验：禁止 ../ 逃逸出外部存储根目录
                        File localFile = resolveUnder(rootDir, f);
                        if (localFile == null) {
                            return createPlainTextResponse(Response.Status.FORBIDDEN, "403");
                        }
                        String file = localFile.getAbsolutePath();
                        InputStream linked = LocalConfigSources.open(mContext, localFile);
                        if (linked != null) {
                            Response response = NanoHTTPD.newChunkedResponse(Response.Status.OK, "application/octet-stream", linked);
                            response.addHeader("Cache-Control", "no-store");
                            return response;
                        }
                        synchronized (LocalConfigSources.IO_LOCK) {
                            if (localFile.exists()) {
                                if (localFile.isFile()) {
                                    return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "application/octet-stream", new FileInputStream(localFile));
                                } else {
                                    return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, fileList(root, f));
                                }
                            } else {
                                return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, "File " + file + " not found!");
                            }
                        }
                    } catch (Throwable th) {
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, th.getMessage());
                    }
                } else if (fileName.equals("/dns-query")) {
                    String name = session.getParms().get("name");
                    byte[] rs = null;
                    try {
                        rs = OkGoHelper.dnsOverHttps.lookupHttpsForwardSync(name);
                    } catch (Throwable th) {
                        rs = new byte[0];
                    }
                    return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/dns-message", new ByteArrayInputStream(rs), rs.length);
                } else if (fileName.startsWith("/push/")) {
                    String url = fileName.substring(6);
                    if (url.startsWith("b64:")) {
                        try {
                            url = new String(Base64.decode(url.substring(4), Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP), "UTF-8");
                        } catch (UnsupportedEncodingException e) {
                            e.printStackTrace();
                        }
                    } else {
                        url = URLDecoder.decode(url);
                    }
                    Intent pushIntent = new Intent(Actions.PUSH);
                    pushIntent.setPackage(mContext.getPackageName());
                    pushIntent.putExtra("url", url);
                    mContext.sendBroadcast(pushIntent);
                    return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "ok");    
                } else if (fileName.equals("/action")) {
                    return handleAction(session.getParms());
                } else if (fileName.equals("/media")) {
                    return handleMedia();
                }  else if (fileName.startsWith("/proxyM3u8")) {
//                    com.github.tvbox.osc.util.LOG.i("echo-proxyM3u8 length:" + (m3u8Content == null ? 0 : m3u8Content.length()));
                    return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", m3u8Content == null ? "" : m3u8Content);
                }
                 else if (fileName.startsWith("/dash/")) {
                    String dashData = App.getInstance().getDashData();
                    try {
                        String data = new String(Base64.decode(dashData, Base64.DEFAULT | Base64.NO_WRAP), "UTF-8");
                        return NanoHTTPD.newFixedLengthResponse(
                                Response.Status.OK,
                                "application/dash+xml",
                                data
                        );
                    } catch (Throwable th) {
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, dashData);
                    }
                }
            } else if (session.getMethod() == Method.POST) {
                Map<String, String> files = new HashMap<String, String>();
                try {
                    if (session.getHeaders().containsKey("content-type")) {
                        String hd = session.getHeaders().get("content-type");
                        if (hd != null) {
                            // cuke: 修正中文乱码问题
                            if (hd.toLowerCase().contains("multipart/form-data") && !hd.toLowerCase().contains("charset=")) {
                                Matcher matcher = getPattern("[ |\t]*(boundary[ |\t]*=[ |\t]*['|\"]?[^\"^'^;^,]*['|\"]?)", Pattern.CASE_INSENSITIVE).matcher(hd);
                                String boundary = matcher.find() ? matcher.group(1) : null;
                                if (boundary != null) {
                                    session.getHeaders().put("content-type", "multipart/form-data; charset=utf-8; " + boundary);
                                }
                            }
                        }
                    }
                    session.parseBody(files);
                } catch (IOException IOExc) {
                    return createPlainTextResponse(NanoHTTPD.Response.Status.INTERNAL_ERROR, "SERVER INTERNAL ERROR: IOException: " + IOExc.getMessage());
                } catch (NanoHTTPD.ResponseException rex) {
                    return createPlainTextResponse(rex.getStatus(), rex.getMessage());
                }
                for (RequestProcess process : postRequestList) {
                    if (process.isRequest(session, fileName)) {
                        return process.doResponse(session, fileName, session.getParms(), files);
                    }
                }
                try {
                    Map<String, String> params = session.getParms();
                    if (fileName.equals("/transfer/progress")) {
                        transferProgressName = safeTransferName(params.get("name"));
                        try { transferProgress = Math.max(0, Math.min(100, Integer.parseInt(params.get("progress")))); }
                        catch (Throwable ignored) { transferProgress = 0; }
                        return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    } else if (fileName.equals("/transfer/upload")) {
                        String name = safeTransferName(params.get("name"));
                        for (String k : files.keySet()) {
                            if ("file".equals(k) || k.startsWith("files-")) {
                                String tmpFile = files.get(k);
                                File tmp = new File(tmpFile);
                                if (!name.isEmpty() && tmp.exists()) {
                                    synchronized (RemoteServer.class) {
                                        File target = uniqueTransferFile(name);
                                        target.createNewFile();
                                        FileUtils.copyFile(tmp, target);
                                    }
                                    transferProgress = 100;
                                }
                                if (tmp.exists()) tmp.delete();
                            }
                        }
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    } else if (fileName.equals("/transfer/delete")) {
                        String name = safeTransferName(params.get("name"));
                        if (!name.isEmpty()) {
                            File target = new File(getTransferDirectory(), name);
                            if (target.exists() && target.isFile()) target.delete();
                        }
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    } else if (fileName.equals("/upload")) {
                        String path = params.get("path");
                        for (String k : files.keySet()) {
                            if (k.startsWith("files-")) {
                                String fn = params.get(k);
                                String tmpFile = files.get(k);
                                File tmp = new File(tmpFile);
                                File rootDir = Environment.getExternalStorageDirectory();
                                String root = rootDir.getAbsolutePath();
                                File file = resolveUnder(rootDir, (path == null ? "" : path + "/") + fn);
                                if (file == null) {
                                    if (tmp.exists()) tmp.delete();
                                    continue;
                                }
                                if (file.exists())
                                    file.delete();
                                if (tmp.exists()) {
                                    if (fn.toLowerCase().endsWith(".zip")) {
                                        unzip(tmp, root + "/" + path);
                                    } else {
                                        FileUtils.copyFile(tmp, file);
                                    }
                                }
                                if (tmp.exists())
                                    tmp.delete();
                            }
                        }
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    } else if (fileName.equals("/newFolder")) {
                        String path = params.get("path");
                        String name = params.get("name");
                        if (name == null || name.isEmpty() || name.contains("..")) {
                            return createPlainTextResponse(Response.Status.BAD_REQUEST, "bad name");
                        }
                        File rootDir = Environment.getExternalStorageDirectory();
                        File file = resolveUnder(rootDir, (path == null ? "" : path + "/") + name);
                        if (file == null) {
                            return createPlainTextResponse(Response.Status.FORBIDDEN, "403");
                        }
                        if (!file.exists()) {
                            file.mkdirs();
                            File flag = new File(file, ".koreplay_folder");
                            if (!flag.exists())
                                flag.createNewFile();
                        }
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    } else if (fileName.equals("/delFolder")) {
                        String path = params.get("path");
                        File rootDir = Environment.getExternalStorageDirectory();
                        String root = rootDir.getAbsolutePath();
                        File file = resolveUnder(rootDir, path);
                        if (file == null || file.getAbsolutePath().equals(root)) {
                            return createPlainTextResponse(Response.Status.FORBIDDEN, "403");
                        }
                        if (file.exists()) {
                            FileUtils.recursiveDelete(file);
                        }
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    } else if (fileName.equals("/delFile")) {
                        String path = params.get("path");
                        File rootDir = Environment.getExternalStorageDirectory();
                        String root = rootDir.getAbsolutePath();
                        File file = resolveUnder(rootDir, path);
                        if (file == null || file.getAbsolutePath().equals(root)) {
                            return createPlainTextResponse(Response.Status.FORBIDDEN, "403");
                        }
                        if (file.exists()) {
                            file.delete();
                        }
                        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                    }
                } catch (Throwable th) {
                    return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
                }
            }
        }
        //default page: index.html
        return getRequestList.get(0).doResponse(session, "", null, null);
    }

    public static File getTransferDirectory() {
        File dir = new File(Environment.getExternalStorageDirectory(), "Koreplay/Transfer");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String safeTransferName(String value) {
        if (value == null) return "";
        String name = value.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.trim();
        if (name.length() == 0 || ".".equals(name) || "..".equals(name)) return "";
        return name.replaceAll("[^a-zA-Z0-9._\\-一-龥() ]", "_");
    }

    private static synchronized File uniqueTransferFile(String name) {
        File directory = getTransferDirectory();
        File target = new File(directory, name);
        if (!target.exists()) return target;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        int index = 1;
        do {
            target = new File(directory, base + " (" + index + ")" + extension);
            index++;
        } while (target.exists());
        return target;
    }

    private Response transferFiles() {
        JsonArray array = new JsonArray();
        File[] files = getTransferDirectory().listFiles();
        if (files != null) {
            Arrays.sort(files, new Comparator<File>() {
                @Override public int compare(File a, File b) { return a.getName().compareToIgnoreCase(b.getName()); }
            });
            for (File file : files) {
                if (!file.isFile()) continue;
                JsonObject item = new JsonObject();
                item.addProperty("name", file.getName());
                item.addProperty("size", file.length());
                item.addProperty("modified", file.lastModified());
                array.add(item);
            }
        }
        return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", array.toString());
    }

    /**
     * 允许的 Host：只能是 IP 字面量或 localhost。
     * DNS rebinding 必须借助域名，因此这里直接拒绝域名形式的 Host。
     */
    private static final Pattern ALLOWED_HOST = Pattern.compile(
            "^(?:localhost|(?:\\d{1,3}\\.){3}\\d{1,3}|\\[[0-9a-fA-F:.]+\\])(?::\\d{1,5})?$");

    /**
     * 敏感接口：会代用户出网、读写文件、投递广播或修改状态的接口。
     * 静态资源（首页、css、js、图标）不在其中，保证界面本身可以直接打开。
     */
    private boolean isSensitiveRequest(String fileName, IHTTPSession session) {
        if (session.getMethod() == Method.POST) return true;
        if (isProxyRequest(fileName, session.getParms())) return true;
        if (fileName.startsWith("/file/")) return true;
        if (fileName.equals("/dns-query")) return true;
        if (fileName.equals("/action")) return true;
        if (fileName.equals("/media")) return true;
        if (fileName.startsWith("/push/")) return true;
        if (fileName.startsWith("/transfer/")) return true;
        return false;
    }

    /**
     * 请求是否来自可信上下文：
     * 1. Host 必须是 IP 字面量或 localhost（阻断 DNS rebinding）；
     * 2. 浏览器发起的跨站请求（Sec-Fetch-Site 非 same-origin/none）一律拒绝；
     * 3. 带 Origin 的请求必须与 Host 同源。
     * 原生 OkHttp/ExoPlayer 等客户端不发送这些头，因此不受影响。
     */
    private boolean isRequestTrusted(IHTTPSession session) {
        Map<String, String> headers = session.getHeaders();
        if (headers == null) return true;
        String host = headers.get("host");
        if (host != null && !ALLOWED_HOST.matcher(host.trim()).matches()) return false;
        String site = headers.get("sec-fetch-site");
        if (site != null) {
            String value = site.trim().toLowerCase(Locale.US);
            if (!"same-origin".equals(value) && !"none".equals(value)) return false;
        }
        String origin = headers.get("origin");
        if (origin != null && !origin.isEmpty()) {
            String requestHost = host == null ? "" : host.trim();
            if (!origin.equalsIgnoreCase("http://" + requestHost)
                    && !origin.equalsIgnoreCase("https://" + requestHost)) return false;
        }
        return true;
    }

    /**
     * 把相对路径解析到 root 之下；越界（../ 或绝对路径）返回 null。
     */
    private static File resolveUnder(File root, String relative) {
        try {
            File rootCanonical = root.getCanonicalFile();
            String relativePath = relative == null ? "" : relative;
            while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
            File target = new File(rootCanonical, relativePath).getCanonicalFile();
            String rootPath = rootCanonical.getPath();
            if (target.getPath().equals(rootPath)) return target;
            if (!target.getPath().startsWith(rootPath + File.separator)) return null;
            return target;
        } catch (IOException e) {
            return null;
        }
    }

    private boolean isProxyRequest(String fileName, Map<String, String> params) {
        if (params == null) return false;
        if (!params.containsKey("do") && !params.containsKey("go")) return false;
        return fileName.equals("/proxy") || fileName.equals("/");
    }

    private Response handleProxy(IHTTPSession session) {
        Map<String, String> params = session.getParms();
        params.putAll(session.getHeaders());
        if (params.containsKey("do")) {
            boolean isDanmuProxy = "danmu".equals(params.get("do"));
            if (isDanmuProxy) normalizeDanmuParams(params);
            if (isDanmuProxy) LOG.i("echo-proxy-danmu params: " + params.toString());
            Object[] rs = ApiConfig.get().proxyLocal(params);
            return getProxy(rs);
        }
        if (params.containsKey("go")) {
            Object[] rs = Proxy.proxy(params);
            return getProxy(rs);
        }
        return getProxy(null);
    }

    private Response handleAction(Map<String, String> params) {
        if (params == null) return createPlainTextResponse(Response.Status.OK, "ok");
        String action = params.get("do");
        if ("refresh".equals(action)) {
            handleRefreshAction(params);
        }
        return createPlainTextResponse(Response.Status.OK, "ok");
    }

    private void handleRefreshAction(Map<String, String> params) {
        String type = params.get("type");
        if ("danmaku".equals(type)) {
            String path = params.get("path");
            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_DANMU_REFRESH, path == null ? "" : path));
        }
    }

    private Response handleMedia() {
        try {
            android.app.Activity activity = App.getInstance().getCurrentActivity();
            if (activity == null) return createJSONResponse(Response.Status.OK, "{}");
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            final com.google.gson.JsonObject[] result = new com.google.gson.JsonObject[1];
            result[0] = new com.google.gson.JsonObject();
            final android.app.Activity act = activity;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (act instanceof com.github.tvbox.osc.base.MediaInfoProvider) {
                            result[0] = ((com.github.tvbox.osc.base.MediaInfoProvider) act).getMediaInfo();
                        }
                    } catch (Throwable th) {
                        LOG.e("echo-media handleMedia error: " + th.getMessage());
                    } finally {
                        latch.countDown();
                    }
                }
            });
            latch.await(2, java.util.concurrent.TimeUnit.SECONDS);
            return createJSONResponse(Response.Status.OK, result[0].toString());
        } catch (Throwable th) {
            LOG.e("echo-media error: " + th.getMessage());
            return createJSONResponse(Response.Status.OK, "{}");
        }
    }

    private void normalizeDanmuParams(Map<String, String> params) {
        try {
            VodInfo vodInfo = App.getInstance().getVodInfo();
            if (vodInfo == null) return;
            if (!TextUtils.isEmpty(vodInfo.name)) params.put("vodName", vodInfo.name);
            if (!isNumeric(params.get("vodIndex"))) {
                String episode = getCurrentEpisodeIndex(vodInfo);
                if (!TextUtils.isEmpty(episode)) params.put("vodIndex", episode);
            }
        } catch (Throwable th) {
            LOG.e("echo-proxy-danmu normalize error: " + th.getMessage());
        }
    }

    private String getCurrentEpisodeIndex(VodInfo vodInfo) {
        if (vodInfo.seriesMap != null && !TextUtils.isEmpty(vodInfo.playFlag)) {
            java.util.List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
            if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                VodInfo.VodSeries current = series.get(vodInfo.playIndex);
                if (current != null && !TextUtils.isEmpty(current.name)) {
                    String number = extractNumber(current.name);
                    return TextUtils.isEmpty(number) ? current.name : number;
                }
            }
        }
        return String.valueOf(Math.max(0, vodInfo.playIndex) + 1);
    }

    private boolean isNumeric(String text) {
        return !TextUtils.isEmpty(text) && text.matches("\\d+");
    }

    private String extractNumber(String text) {
        if (TextUtils.isEmpty(text)) return "";
        Matcher matcher = getPattern("\\d+").matcher(text);
        return matcher.find() ? matcher.group() : "";
    }

    public void setDataReceiver(DataReceiver receiver) {
        mDataReceiver = receiver;
    }

    public DataReceiver getDataReceiver() {
        return mDataReceiver;
    }

    public boolean isStarting() {
        return isStarted;
    }

    public String getServerAddress() {
        // 没开局域网遥控时服务只绑了回环地址，报局域网 IP 是骗人的，直接给本机地址
        if (!lanEnabled) return getLoadAddress();
        String ipAddress = getLocalIPAddress(mContext);
        return "http://" + ipAddress + ":" + RemoteServer.serverPort + "/";
    }

    public String getLoadAddress() {
        return "http://127.0.0.1:" + RemoteServer.serverPort + "/";
    }

    public static Response createPlainTextResponse(Response.IStatus status, String text) {
        return newFixedLengthResponse(status, NanoHTTPD.MIME_PLAINTEXT, text);
    }

    public static Response createJSONResponse(Response.IStatus status, String text) {
        return newFixedLengthResponse(status, "application/json", text);
    }

    @SuppressLint("DefaultLocale")
    public static String getLocalIPAddress(Context context) {
        WifiManager wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        int ipAddress = wifiManager.getConnectionInfo().getIpAddress();
        if (ipAddress == 0) {
            try {
                Enumeration<NetworkInterface> enumerationNi = NetworkInterface.getNetworkInterfaces();
                while (enumerationNi.hasMoreElements()) {
                    NetworkInterface networkInterface = enumerationNi.nextElement();
                    String interfaceName = networkInterface.getDisplayName();
                    if (interfaceName.equals("eth0") || interfaceName.equals("wlan0")) {
                        Enumeration<InetAddress> enumIpAddr = networkInterface.getInetAddresses();
                        while (enumIpAddr.hasMoreElements()) {
                            InetAddress inetAddress = enumIpAddr.nextElement();
                            if (!inetAddress.isLoopbackAddress() && inetAddress instanceof Inet4Address) {
                                return inetAddress.getHostAddress();
                            }
                        }
                    }
                }
            } catch (SocketException e) {
                e.printStackTrace();
            }
        } else {
            return String.format("%d.%d.%d.%d", (ipAddress & 0xff), (ipAddress >> 8 & 0xff), (ipAddress >> 16 & 0xff), (ipAddress >> 24 & 0xff));
        }
        return "0.0.0.0";
    }

    String fileTime(long time, String fmt) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(time);
        Date date = calendar.getTime();
        SimpleDateFormat sdf = new SimpleDateFormat(fmt);
        return sdf.format(date);
    }

    String fileList(String root, String path) {
        File file = new File(root + "/" + path);
        File[] list = file.listFiles();
        JsonObject info = new JsonObject();
        info.addProperty("remote", getServerAddress().replace("http://", "clan://"));
        info.addProperty("del", 0);
        if (path.isEmpty()) {
            info.addProperty("parent", ".");
        } else {
            info.addProperty("parent", file.getParentFile().getAbsolutePath().replace(root + "/", "").replace(root, ""));
        }
        if (list == null || list.length == 0) {
            info.add("files", new JsonArray());
            return info.toString();
        }
        Arrays.sort(list, new Comparator<File>() {
            @Override
            public int compare(File o1, File o2) {
                if (o1.isDirectory() && o2.isFile()) return -1;
                return o1.isFile() && o2.isDirectory() ? 1 : o1.getName().compareTo(o2.getName());
            }
        });
        JsonArray result = new JsonArray();
        for (File f : list) {
            if (f.getName().startsWith(".")) {
                if (f.getName().equals(".koreplay_folder")) {
                    info.addProperty("del", 1);
                }
                continue;
            }
            JsonObject fileObj = new JsonObject();
            fileObj.addProperty("name", f.getName());
            fileObj.addProperty("path", f.getAbsolutePath().replace(root + "/", ""));
            fileObj.addProperty("time", fileTime(f.lastModified(), "yyyy/MM/dd aHH:mm:ss"));
            fileObj.addProperty("dir", f.isDirectory() ? 1 : 0);
            result.add(fileObj);
        }
        info.add("files", result);
        return info.toString();
    }

    void unzip(File zipFilePath, String destDirectory) throws Throwable {
        File destDir = new File(destDirectory);
        if (!destDir.exists()) {
            destDir.mkdirs();
        }
        ZipFile zip = new ZipFile(zipFilePath);
        Enumeration<ZipEntry> iter = (Enumeration<ZipEntry>) zip.entries();
        while (iter.hasMoreElements()) {
            ZipEntry entry = iter.nextElement();
            InputStream is = zip.getInputStream(entry);
            String filePath = destDirectory + File.separator + entry.getName();
            if (!entry.isDirectory()) {
                extractFile(is, filePath);
            } else {
                File dir = new File(filePath);
                if (!dir.exists())
                    dir.mkdirs();
                File flag = new File(dir + "/.koreplay_folder");
                if (!flag.exists())
                    flag.createNewFile();
            }
        }
    }

    void extractFile(InputStream inputStream, String destFilePath) throws Throwable {
        File dst = new File(destFilePath);
        if (dst.exists())
            dst.delete();
        BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(destFilePath));
        byte[] bytesIn = new byte[2048];
        int len = inputStream.read(bytesIn);
        while (len > 0) {
            bos.write(bytesIn, 0, len);
            len = inputStream.read(bytesIn);
        }
        bos.close();
    }

}

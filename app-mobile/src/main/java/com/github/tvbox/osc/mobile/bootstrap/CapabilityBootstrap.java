package com.github.tvbox.osc.mobile.bootstrap;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;
import android.os.Process;
import android.util.Base64;

import com.github.tvbox.osc.mobile.BuildConfig;
import com.github.tvbox.osc.mobile.security.NativeIdentity;
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller;
import com.github.tvbox.osc.mobile.plugins.manager.PluginCompatibility;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexClassLoader;

/** Authenticates independently versioned plugins before initializing business code. */
public final class CapabilityBootstrap {
    private static AssetManager assets;
    private static boolean installed;
    private static File libraries;
    private static final Set<String> installedCapabilities = new HashSet<>();
    private static final Set<String> extensionIds = new HashSet<>();
    private static final Map<String, String> pluginFailures = new LinkedHashMap<>();

    private CapabilityBootstrap() {}

    public static AssetManager assets() { return assets; }
    public static synchronized boolean hasCapability(String id) {
        return BuildConfig.DEBUG || installedCapabilities.contains(id);
    }
    public static synchronized Set<String> installedCapabilities() {
        return new HashSet<>(installedCapabilities);
    }
    /** Loaded extension plugins. The host catalog never names them; they are found by scanning installed files. */
    public static synchronized Set<String> extensionIds() { return new HashSet<>(extensionIds); }
    public static synchronized Map<String, String> pluginFailures() { return new LinkedHashMap<>(pluginFailures); }
    public static String libraryPath(String name) {
        File file = libraries == null ? null : new File(libraries, System.mapLibraryName(name));
        return file != null && file.isFile() ? file.getAbsolutePath() : null;
    }

    public static synchronized void install(Context context) throws Exception {
        if (BuildConfig.DEBUG || installed) return;
        long started = android.os.SystemClock.elapsedRealtime();
        if (!NativeIdentity.INSTANCE.verify(context)) throw new SecurityException("Invalid release issuer");
        byte[] key = NativeIdentity.INSTANCE.payloadKey(context);
        if (key == null || key.length != 32) throw new SecurityException("Capability key unavailable");
        ArrayList<File> packages = new ArrayList<>();
        File root;
        File nativeDir;
        try (ZipFile apk = new ZipFile(context.getApplicationInfo().sourceDir)) {
            byte[] payload = read(apk, "assets/koreplay/protection.json");
            JSONObject manifest = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            byte[] encodedCertificate = Base64.decode(manifest.getString("signingCertificate"), Base64.DEFAULT);
            if (!hex(sha(encodedCertificate)).equals(BuildConfig.RELEASE_CERTIFICATE_SHA256)) throw new SecurityException("Wrong capability issuer");
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(encodedCertificate));
            Signature verifier = Signature.getInstance(certificate.getPublicKey().getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA");
            verifier.initVerify(certificate);
            verifier.update(payload);
            if (!verifier.verify(read(apk, "assets/koreplay/protection.sig"))) throw new SecurityException("Invalid capability signature");
            if (manifest.getInt("schema") != 1 || !manifest.getString("applicationId").equals(context.getPackageName()) ||
                    manifest.getLong("versionCode") != BuildConfig.VERSION_CODE) throw new SecurityException("Wrong capability version");
            installedCapabilities.clear();
            extensionIds.clear();
            pluginFailures.clear();
            installedCapabilities.add("host");
            JSONObject system = manifest.getJSONObject("pluginSystem");
            if (!hex(sha(key)).equals(system.getString("keyId"))) throw new SecurityException("Plugin key version unavailable");
            root = new File(context.getNoBackupFilesDir(), "capabilities/plugin-v2");
            nativeDir = new File(root, "lib");
            if (!nativeDir.isDirectory() && !nativeDir.mkdirs()) throw new IOException("Cannot create capability storage");
            JSONArray abis = manifest.getJSONArray("abis");
            Set<String> provided = new HashSet<>();
            for (int i = 0; i < abis.length(); i++) provided.add(abis.getString(i));
            String abi = null;
            for (String supported : Process.is64Bit() ? Build.SUPPORTED_64_BIT_ABIS : Build.SUPPORTED_32_BIT_ABIS) {
                if (provided.contains(supported)) { abi = supported; break; }
            }
            if (abi == null) throw new SecurityException("Unsupported capability ABI");
            Set<String> nativeNames = new HashSet<>();
            Map<String, JSONObject> candidates = new LinkedHashMap<>();
            Map<String, File> pluginFiles = new LinkedHashMap<>();
            Iterator<String> supportedIds = system.getJSONObject("apis").keys();
            while (supportedIds.hasNext()) {
                String id = supportedIds.next();
                if (!id.matches("[a-z][a-z0-9-]{0,39}")) throw new SecurityException("Invalid capability ID");
                File installedPlugin = new File(context.getNoBackupFilesDir(), "plugins/" + id + "-" + abi + ".koreplugin");
                if (installedPlugin.isFile()) {
                    try {
                        JSONObject external = PluginPackageInstaller.validate(context, installedPlugin);
                        if (!id.equals(external.getString("pluginId")) || !abi.equals(external.getJSONArray("abis").getString(0))) {
                            throw new SecurityException("Installed plugin identity mismatch");
                        }
                        candidates.put(id, external);
                        pluginFiles.put(id, installedPlugin);
                    } catch (Exception invalidPlugin) {
                        android.util.Log.e("CapabilityBootstrap", "Rejected installed plugin " + id, invalidPlugin);
                        pluginFailures.put(id, invalidPlugin.getMessage() == null ? "插件无法验证，请更新此插件。" : invalidPlugin.getMessage());
                    }
                }
            }
            // Extension plugins: any other installed file for this ABI whose signed manifest says it is one.
            Set<String> extensions = new HashSet<>();
            JSONObject builtinIds = system.getJSONObject("apis");
            String suffix = "-" + abi + ".koreplugin";
            File[] installedFiles = new File(context.getNoBackupFilesDir(), "plugins").listFiles();
            if (installedFiles != null) {
                Arrays.sort(installedFiles);
                for (File file : installedFiles) {
                    String name = file.getName();
                    if (!file.isFile() || !name.endsWith(suffix)) continue;
                    String id = name.substring(0, name.length() - suffix.length());
                    if (builtinIds.has(id) || !id.matches("[a-z][a-z0-9]{0,39}")) continue;
                    try {
                        JSONObject external = PluginPackageInstaller.validate(context, file);
                        if (!"extension".equals(external.optString("kind")) || !id.equals(external.getString("pluginId")) ||
                                !abi.equals(external.getJSONArray("abis").getString(0))) {
                            throw new SecurityException("Installed plugin identity mismatch");
                        }
                        candidates.put(id, external);
                        pluginFiles.put(id, file);
                        extensions.add(id);
                    } catch (Exception invalidPlugin) {
                        android.util.Log.e("CapabilityBootstrap", "Rejected installed extension " + id, invalidPlugin);
                        pluginFailures.put(id, invalidPlugin.getMessage() == null ? "插件无法验证，请更新此插件。" : invalidPlugin.getMessage());
                    }
                }
            }
            long validated = android.os.SystemClock.elapsedRealtime();
            Set<String> incompatible = new HashSet<>();
            for (Map.Entry<String, JSONObject> consumer : candidates.entrySet()) {
                for (Map.Entry<String, JSONObject> provider : candidates.entrySet()) {
                    if (consumer.getKey().equals(provider.getKey())) continue;
                    try { PluginCompatibility.checkPair(consumer.getValue(), provider.getValue()); }
                    catch (Exception error) {
                        incompatible.add(consumer.getKey());
                        pluginFailures.put(consumer.getKey(), error.getMessage());
                    }
                }
            }
            for (String id : incompatible) candidates.remove(id);
            // An extension calls into the plugins it was built against (usually the UI); without them it cannot run.
            boolean dropped = true;
            while (dropped) {
                dropped = false;
                for (String id : new ArrayList<>(extensions)) {
                    if (!candidates.containsKey(id)) continue;
                    JSONArray required = candidates.get(id).optJSONArray("requires");
                    if (required != null) {
                        for (int dependency = 0; dependency < required.length(); dependency++) {
                            String provider = required.getString(dependency);
                            if (provider.equals("host") || candidates.containsKey(provider)) continue;
                            candidates.remove(id);
                            pluginFailures.put(id, "需要先安装 " + provider + " 插件");
                            dropped = true;
                            break;
                        }
                        if (!candidates.containsKey(id)) continue;
                    }
                    JSONObject imports = candidates.get(id).getJSONObject("compatibility").getJSONObject("imports");
                    Iterator<String> providers = imports.keys();
                    while (providers.hasNext()) {
                        String provider = providers.next();
                        if (provider.equals("host") || imports.optString(provider).isEmpty() || candidates.containsKey(provider)) continue;
                        candidates.remove(id);
                        pluginFailures.put(id, "需要先安装" + ("ui".equals(provider) ? "界面插件" : " " + provider + " 插件"));
                        dropped = true;
                        break;
                    }
                }
            }
            android.util.Log.i("CapabilityBootstrap", "Validated " + candidates.size() + " plugins in "
                    + (validated - started) + " ms, pair checks " + (android.os.SystemClock.elapsedRealtime() - validated) + " ms");
            for (Map.Entry<String, JSONObject> candidate : candidates.entrySet()) {
                String id = candidate.getKey();
                JSONObject plugin = candidate.getValue().getJSONObject("payload");
                String plainHash = plugin.getString("plainSha256");
                if (!plainHash.matches("[0-9a-f]{64}")) throw new SecurityException("Invalid plugin digest");
                File pack = new File(root, id + "-" + abi + "-" + plainHash + ".apk");
                if (!pack.isFile() || !hash(pack).equals(plainHash)) {
                    // validate() has already checked this payload against the signed manifest; re-check the
                    // bytes actually being decrypted, but only when a decrypt is needed.
                    byte[] encrypted;
                    try (ZipFile externalZip = new ZipFile(pluginFiles.get(id))) { encrypted = read(externalZip, "payload.kpg"); }
                    if (encrypted.length != plugin.getLong("size") || !hex(sha(encrypted)).equals(plugin.getString("sha256"))) throw new SecurityException("Modified capability pack");
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, Base64.decode(plugin.getString("iv"), Base64.DEFAULT)));
                    cipher.updateAAD((context.getPackageName() + "|plugin-v2|" + id + "|" + abi + "|" + system.getString("keyId")).getBytes(StandardCharsets.UTF_8));
                    // GCM releases plaintext only after the tag is checked. Newer CipherInputStream sizes each
                    // 512-byte read by getOutputSize(), which for GCM grows with everything buffered so far,
                    // so a large plugin reallocates a buffer the size of the whole payload on every read and
                    // startup never finishes. The payload is already in memory; decrypt it in one call.
                    atomicWrite(pack, new ByteArrayInputStream(cipher.doFinal(encrypted)));
                    if (!hash(pack).equals(plainHash)) throw new SecurityException("Invalid decrypted capability");
                }
                packages.add(pack);
                // The signed manifest lists every bundle file's digest, and the pack was just matched to
                // plainSha256, so libraries need not be decompressed only to learn what they should hash to.
                Map<String, String> signedDigests = new HashMap<>();
                JSONArray signedFiles = candidate.getValue().getJSONArray("files");
                for (int index = 0; index < signedFiles.length(); index++) {
                    JSONObject file = signedFiles.getJSONObject(index);
                    signedDigests.put(file.getString("path"), file.getString("sha256"));
                }
                try (ZipFile bundle = new ZipFile(pack)) {
                    Enumeration<? extends ZipEntry> entries = bundle.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        String prefix = "lib/" + abi + "/";
                        if (!entry.getName().startsWith(prefix) || entry.isDirectory()) continue;
                        String name = entry.getName().substring(prefix.length());
                        if (!name.matches("lib[A-Za-z0-9_+.-]+\\.so") || !nativeNames.add(name)) throw new SecurityException("Invalid native dependency");
                        File target = new File(nativeDir, name);
                        String expected = signedDigests.get(entry.getName());
                        if (expected == null) throw new SecurityException("Unlisted native dependency");
                        if (!target.isFile() || !hash(target).equals(expected)) {
                            try (InputStream stream = bundle.getInputStream(entry)) { atomicWrite(target, stream); }
                            if (!hash(target).equals(expected)) throw new SecurityException("Invalid native dependency");
                        }
                    }
                }
                installedCapabilities.add(id);
                if (extensions.contains(id)) extensionIds.add(id);
            }
            // A removed plugin must not leave loadable native libraries behind.
            File[] cachedLibraries = nativeDir.listFiles();
            if (cachedLibraries != null) for (File file : cachedLibraries) {
                if (!nativeNames.contains(file.getName()) && !file.delete()) throw new IOException("Cannot remove stale native library");
            }
        } finally { Arrays.fill(key, (byte) 0); }
        ClassLoader host = context.getClassLoader();
        if (!packages.isEmpty()) {
            StringBuilder paths = new StringBuilder();
            for (File pack : packages) {
                if (paths.length() > 0) paths.append(File.pathSeparator);
                paths.append(pack.getAbsolutePath());
            }
            // ART keeps one defining class loader, preserving existing JNI/Compose/CatVod type identity.
            Field pathList = BaseDexClassLoader.class.getDeclaredField("pathList");
            pathList.setAccessible(true);
            Object hostPaths = pathList.get(host);
            if (addDexPath(hostPaths, paths.toString())) {
                append(hostPaths, nativeElements(hostPaths, nativeDir), "nativeLibraryPathElements");
            } else {
                // Only for ROMs without DexPathList.addDexPath.
                android.util.Log.w("CapabilityBootstrap", "No DexPathList.addDexPath, attaching packs through a temporary loader");
                DexClassLoader plugins = new DexClassLoader(paths.toString(), context.getCodeCacheDir().getAbsolutePath(), nativeDir.getAbsolutePath(), host);
                Object pluginPaths = pathList.get(plugins);
                append(hostPaths, elementsOf(pluginPaths, "dexElements"), "dexElements");
                append(hostPaths, elementsOf(pluginPaths, "nativeLibraryPathElements"), "nativeLibraryPathElements");
            }
        }
        libraries = nativeDir;
        // Preload shared FFmpeg dependencies by absolute path. Their callers can remain lazy.
        // The app's linker namespace already exists because the identity guard was loaded first.
        for (String name : new String[]{"crypto_python", "ssl_python", "sqlite3_python",
                "crypto_chaquopy", "ssl_chaquopy", "sqlite3_chaquopy",
                "avutil", "swresample", "swscale", "avcodec", "avformat", "avfilter", "avdevice"}) {
            String path = libraryPath(name);
            if (path != null) System.load(path);
        }
        // 往系统给的应用 AssetManager 上直接挂插件，不要另建一个：
        // WebView / Chromium 初始化时要通过它取 ICU 等系统资源，自建的实例取不到，进程会 SIGTRAP。
        AssetManager merged = context.getAssets();
        java.lang.reflect.Method addPath = AssetManager.class.getMethod("addAssetPath", String.class);
        for (File pack : packages) {
            if ((Integer) addPath.invoke(merged, pack.getAbsolutePath()) == 0) throw new IOException("Cannot mount capability assets");
        }
        assets = merged;
        installed = true;
        android.util.Log.i("CapabilityBootstrap", "Loaded " + installedCapabilities + " in "
                + (android.os.SystemClock.elapsedRealtime() - started) + " ms");
    }

    private static Object elementsOf(Object paths, String name) throws Exception {
        Field field = paths.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(paths);
    }

    private static void append(Object target, Object values, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        Object left = field.get(target);
        int first = Array.getLength(left), second = Array.getLength(values);
        Object joined = Array.newInstance(left.getClass().getComponentType(), first + second);
        System.arraycopy(left, 0, joined, 0, first);
        System.arraycopy(values, 0, joined, first, second);
        field.set(target, joined);
    }

    // Registers the packs on the host loader; a temporary DexClassLoader would be a second owner.
    private static boolean addDexPath(Object hostPaths, String paths) throws Exception {
        Method add;
        try {
            add = hostPaths.getClass().getDeclaredMethod("addDexPath", String.class, File.class);
            add.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
        add.invoke(hostPaths, paths, null);
        return true;
    }

    // Newer ART keeps native library elements in their own type; older releases reuse Element.
    private static Object nativeElements(Object hostPaths, File nativeDir) throws Exception {
        Field field = hostPaths.getClass().getDeclaredField("nativeLibraryPathElements");
        field.setAccessible(true);
        Class<?> element = field.get(hostPaths).getClass().getComponentType();
        boolean directoryOnly = element.getName().endsWith("$NativeLibraryElement");
        Constructor<?> constructor = directoryOnly
                ? element.getDeclaredConstructor(File.class)
                : element.getDeclaredConstructor(File.class, boolean.class, File.class, Class.forName("dalvik.system.DexFile"));
        constructor.setAccessible(true);
        Object elements = Array.newInstance(element, 1);
        Array.set(elements, 0, directoryOnly
                ? constructor.newInstance(nativeDir)
                : constructor.newInstance(nativeDir, true, null, null));
        return elements;
    }

    private static boolean sameFiles(JSONArray left, JSONArray right) throws Exception {
        if (left.length() != right.length()) return false;
        Map<String, String> inventory = new HashMap<>();
        for (int index = 0; index < left.length(); index++) {
            JSONObject file = left.getJSONObject(index);
            String key = file.getString("path");
            if (inventory.put(key, file.getLong("size") + ":" + file.getString("sha256")) != null) return false;
        }
        for (int index = 0; index < right.length(); index++) {
            JSONObject file = right.getJSONObject(index);
            String key = file.getString("path");
            if (!Objects.equals(inventory.get(key), file.getLong("size") + ":" + file.getString("sha256"))) return false;
        }
        return true;
    }

    private static void atomicWrite(File target, InputStream stream) throws IOException {
        File temporary = File.createTempFile("install-", ".tmp", target.getParentFile());
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[65536];
                int count;
                while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
                output.getFD().sync();
            }
            if (!temporary.setReadOnly()) throw new IOException("Cannot seal capability file");
            if (!temporary.renameTo(target)) throw new IOException("Cannot commit capability file");
        } finally { if (temporary.exists()) temporary.delete(); }
    }

    private static byte[] read(ZipFile zip, String path) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > 256L * 1024 * 1024) throw new IOException("Missing or oversized capability payload");
        try (InputStream stream = zip.getInputStream(entry); ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[65536]; int count;
            while ((count = stream.read(buffer)) != -1) result.write(buffer, 0, count);
            return result.toByteArray();
        }
    }
    private static byte[] sha(byte[] data) throws Exception { return MessageDigest.getInstance("SHA-256").digest(data); }
    private static String hash(File file) throws Exception { try (InputStream stream = new FileInputStream(file)) { return digest(stream); } }
    private static String digest(InputStream stream) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536]; int count;
        while ((count = stream.read(buffer)) != -1) digest.update(buffer, 0, count);
        return hex(digest.digest());
    }
    private static String hex(byte[] data) {
        StringBuilder result = new StringBuilder(data.length * 2);
        for (byte value : data) result.append(String.format(Locale.ROOT, "%02x", value & 255));
        return result.toString();
    }
}

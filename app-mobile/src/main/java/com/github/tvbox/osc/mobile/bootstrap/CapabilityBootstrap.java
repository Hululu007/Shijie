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
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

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

    private static final Set<String> DEFERRED =
            new HashSet<>(Arrays.asList("node", "python", "media3", "ijk"));
    private static final Map<String, File> deferredPlugins = new java.util.concurrent.ConcurrentHashMap<>();
    private static Context hostContext;
    private static String capabilityAbi;
    private static String capabilityKeyId;
    private static File capabilityCodeDir;
    private static File capabilityNativeDir;

    /** 大插件推迟到第一次用到再解包挂载，启动只处理界面和小插件。 */
    public static void require(String capability) {
        if (installedCapabilities.contains(capability) || !deferredPlugins.containsKey(capability)) return;
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            stageDeferred(capability);
            return;
        }
        // 挂载要动宿主的 class loader，统一放回主线程做；调用方等它完成。
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                stageDeferred(capability);
            } finally {
                ready.countDown();
            }
        });
        try {
            ready.await(30, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static synchronized void stageDeferred(String capability) {
        File file = deferredPlugins.get(capability);
        if (file == null || installedCapabilities.contains(capability)) return;
        deferredPlugins.remove(capability);
        try {
            PluginPackageInstaller.Validated validated = PluginPackageInstaller.validate(hostContext, file);
            JSONObject manifest = validated.getManifest();
            if (!capability.equals(manifest.getString("pluginId"))) {
                throw new SecurityException("Installed plugin identity mismatch");
            }
            JSONObject plugin = manifest.getJSONObject("payload");
            File staged = decrypt(hostContext, file, plugin, manifest, capability, capabilityAbi, capabilityKeyId,
                    validated.getManifestBytes(), validated.getSignature(), capabilityCodeDir);
            File bundle = new File(capabilityCodeDir, capability + "-" + capabilityAbi + ".zip");
            if (!staged.renameTo(bundle)) {
                java.io.FileInputStream source = new java.io.FileInputStream(staged);
                java.io.FileOutputStream target = new java.io.FileOutputStream(bundle);
                try {
                    byte[] buffer = new byte[1 << 16];
                    int count;
                    while ((count = source.read(buffer)) > 0) target.write(buffer, 0, count);
                } finally {
                    source.close();
                    target.close();
                }
                staged.delete();
            }
            Map<String, String> signedDigests = new HashMap<>();
            JSONArray signedFiles = manifest.getJSONArray("files");
            for (int index = 0; index < signedFiles.length(); index++) {
                JSONObject entry = signedFiles.getJSONObject(index);
                signedDigests.put(entry.getString("path"), entry.getString("sha256"));
            }
            Set<String> nativeNames = new HashSet<>();
            try (ZipFile inspect = new ZipFile(bundle)) {
                Enumeration<? extends ZipEntry> entries = inspect.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    if (name.startsWith("lib/" + capabilityAbi + "/")) {
                        byte[] content = readAll(inspect.getInputStream(entry));
                        installNative(capabilityNativeDir, nativeNames, signedDigests, name, content);
                        Arrays.fill(content, (byte) 0);
                    }
                }
            }
            Object hostPaths = pathList(hostContext.getClassLoader());
            if (addDexPath(hostPaths, bundle.getAbsolutePath())) {
                append(hostPaths, nativeElements(hostPaths, capabilityNativeDir), "nativeLibraryPathElements");
            } else {
                throw new IOException("Cannot attach capability code");
            }
            java.lang.reflect.Method addPath = AssetManager.class.getMethod("addAssetPath", String.class);
            if ((Integer) addPath.invoke(hostContext.getAssets(), bundle.getAbsolutePath()) == 0) {
                throw new IOException("Cannot mount capability assets");
            }
            installedCapabilities.add(capability);
            android.util.Log.i("CapabilityBootstrap", "loaded deferred " + capability);
        } catch (Exception error) {
            android.util.Log.e("CapabilityBootstrap", "Deferred capability failed: " + capability, error);
        }
    }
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
        byte[] identifier = NativeIdentity.INSTANCE.keyId(context);
        if (identifier == null || identifier.length != 32) throw new SecurityException("Capability key unavailable");
        List<File> packages = java.util.Collections.synchronizedList(new ArrayList<>());
        List<File> assetPacks = java.util.Collections.synchronizedList(new ArrayList<>());
        File root;
        File nativeDir;
        File codeDir;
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
            byte[] signatureBytes = read(apk, "assets/koreplay/protection.sig");
            if (!verifier.verify(signatureBytes)) throw new SecurityException("Invalid capability signature");
            if (manifest.getInt("schema") != 1 || !manifest.getString("applicationId").equals(context.getPackageName()) ||
                    manifest.getLong("versionCode") != BuildConfig.VERSION_CODE) throw new SecurityException("Wrong capability version");
            installedCapabilities.clear();
            extensionIds.clear();
            pluginFailures.clear();
            installedCapabilities.add("host");
            JSONObject system = manifest.getJSONObject("pluginSystem");
            if (!hex(identifier).equals(system.getString("keyId"))) throw new SecurityException("Plugin key version unavailable");
            root = new File(context.getNoBackupFilesDir(), "capabilities/plugin-v2");
            nativeDir = new File(root, "lib");
            codeDir = new File(root, "code");
            if (!nativeDir.isDirectory() && !nativeDir.mkdirs()) throw new IOException("Cannot create capability storage");
            if (!codeDir.isDirectory() && !codeDir.mkdirs()) throw new IOException("Cannot create capability storage");
            // Older builds kept decrypted packs and dexopt output here; neither belongs on the device now.
            File[] stalePacks = root.listFiles((directory, name) -> name.endsWith(".apk") && !name.endsWith("-assets.apk"));
            if (stalePacks != null) for (File file : stalePacks) file.delete();
            deleteTree(new File(root, "oat"));
            // Every host class the bootstrap does not need lives in this sealed payload; its key only
            // exists when the manifest above verified against the pinned release key.
            JSONObject corePayload = manifest.optJSONObject("corePayload");
            if (corePayload != null) {
                byte[] coreKey = NativeIdentity.INSTANCE.pluginKey(context, "core", "core-payload",
                        corePayload.getString("plainSha256"), payload, signatureBytes);
                if (coreKey == null) throw new SecurityException("Core payload key unavailable");
                byte[] sealed = read(apk, corePayload.getString("path"));
                if (sealed.length != corePayload.getLong("size") || !hex(sha(sealed)).equals(corePayload.getString("sha256"))) {
                    throw new SecurityException("Modified core payload");
                }
                Cipher coreCipher = Cipher.getInstance("AES/GCM/NoPadding");
                coreCipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(coreKey, "AES"),
                        new GCMParameterSpec(128, Base64.decode(corePayload.getString("iv"), Base64.DEFAULT)));
                coreCipher.updateAAD((context.getPackageName() + "|plugin-v2|core|core-payload|" + system.getString("keyId"))
                        .getBytes(StandardCharsets.UTF_8));
                byte[] corePlain = coreCipher.doFinal(sealed);
                Arrays.fill(coreKey, (byte) 0);
                if (!hex(sha(corePlain)).equals(corePayload.getString("plainSha256"))) throw new SecurityException("Invalid core payload");
                File corePack = new File(codeDir, "core.dex");
                atomicWrite(corePack, new ByteArrayInputStream(corePlain));
                Arrays.fill(corePlain, (byte) 0);
                packages.add(corePack);
            }
            JSONArray abis = manifest.getJSONArray("abis");
            Set<String> provided = new HashSet<>();
            for (int i = 0; i < abis.length(); i++) provided.add(abis.getString(i));
            String abi = null;
            for (String supported : Process.is64Bit() ? Build.SUPPORTED_64_BIT_ABIS : Build.SUPPORTED_32_BIT_ABIS) {
                if (provided.contains(supported)) { abi = supported; break; }
            }
            if (abi == null) throw new SecurityException("Unsupported capability ABI");
            capabilityAbi = abi;
            capabilityKeyId = system.getString("keyId");
            Set<String> nativeNames = new HashSet<>();
            Map<String, JSONObject> candidates = new LinkedHashMap<>();
            Map<String, byte[]> pluginKeys = new LinkedHashMap<>();
            Map<String, byte[]> pluginManifests = new LinkedHashMap<>();
            Map<String, byte[]> pluginSignatures = new LinkedHashMap<>();
            Map<String, File> pluginFiles = new LinkedHashMap<>();
            Iterator<String> supportedIds = system.getJSONObject("apis").keys();
            while (supportedIds.hasNext()) {
                String id = supportedIds.next();
                if (!id.matches("[a-z][a-z0-9-]{0,39}")) throw new SecurityException("Invalid capability ID");
                File installedPlugin = new File(context.getNoBackupFilesDir(), "plugins/" + id + "-" + abi + ".koreplugin");
                if (installedPlugin.isFile()) {
                    if (DEFERRED.contains(id)) {
                        deferredPlugins.put(id, installedPlugin);
                        continue;
                    }
                    try {
                        PluginPackageInstaller.Validated external = PluginPackageInstaller.validate(context, installedPlugin);
                        if (!id.equals(external.getManifest().getString("pluginId")) || !abi.equals(external.getManifest().getJSONArray("abis").getString(0))) {
                            throw new SecurityException("Installed plugin identity mismatch");
                        }
                        candidates.put(id, external.getManifest());
                        pluginKeys.put(id, external.getPayloadKey());
                        pluginManifests.put(id, external.getManifestBytes());
                        pluginSignatures.put(id, external.getSignature());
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
                        PluginPackageInstaller.Validated external = PluginPackageInstaller.validate(context, file);
                        if (!"extension".equals(external.getManifest().optString("kind")) || !id.equals(external.getManifest().getString("pluginId")) ||
                                !abi.equals(external.getManifest().getJSONArray("abis").getString(0))) {
                            throw new SecurityException("Installed plugin identity mismatch");
                        }
                        candidates.put(id, external.getManifest());
                        pluginKeys.put(id, external.getPayloadKey());
                        pluginManifests.put(id, external.getManifestBytes());
                        pluginSignatures.put(id, external.getSignature());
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
            // Staging is CPU bound (AES-GCM plus deflate), so plugins are unpacked in parallel while the
            // attach step below stays sequential: the class loader is only touched from the main thread.
            final String stagedAbi = abi;
            final java.util.concurrent.atomic.AtomicReference<Exception> stagingFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            java.util.List<java.util.concurrent.Future<?>> stagingTasks = new ArrayList<>();
            java.util.concurrent.ExecutorService stagingPool = java.util.concurrent.Executors.newFixedThreadPool(
                    Math.max(1, Math.min(4, candidates.size())));
            for (Map.Entry<String, JSONObject> candidate : candidates.entrySet()) {
                stagingTasks.add(stagingPool.submit(() -> {
                String id = candidate.getKey();
                JSONObject plugin = candidate.getValue().getJSONObject("payload");
                String plainHash = plugin.getString("plainSha256");
                if (!plainHash.matches("[0-9a-f]{64}")) throw new SecurityException("Invalid plugin digest");
                // The signed manifest lists every bundle file's digest, and the payload is matched to
                // plainSha256, so libraries need not be decompressed only to learn what they should hash to.
                Map<String, String> signedDigests = new HashMap<>();
                JSONArray signedFiles = candidate.getValue().getJSONArray("files");
                for (int index = 0; index < signedFiles.length(); index++) {
                    JSONObject file = signedFiles.getJSONObject(index);
                    signedDigests.put(file.getString("path"), file.getString("sha256"));
                }
                {
                    long stageStarted = android.os.SystemClock.elapsedRealtime();
                    File plainFile = decrypt(context, pluginFiles.get(id), plugin, candidate.getValue(), id, stagedAbi,
                            system.getString("keyId"), pluginManifests.get(id), pluginSignatures.get(id), codeDir);
                    // The decrypted archive already contains classes, assets and (rarely) native libraries, so it
                    // serves as both the code pack and the asset pack; re-packing it only added disk traffic.
                    File bundlePack = new File(codeDir, id + "-" + stagedAbi + ".zip");
                    if (!plainFile.renameTo(bundlePack)) {
                        java.io.FileInputStream source = new java.io.FileInputStream(plainFile);
                        java.io.FileOutputStream target = new java.io.FileOutputStream(bundlePack);
                        try {
                            byte[] buffer = new byte[1 << 16];
                            int count;
                            while ((count = source.read(buffer)) > 0) target.write(buffer, 0, count);
                        } finally {
                            source.close();
                            target.close();
                        }
                        plainFile.delete();
                    }
                    try (ZipFile inspect = new ZipFile(bundlePack)) {
                        Enumeration<? extends ZipEntry> entries = inspect.entries();
                        while (entries.hasMoreElements()) {
                            ZipEntry entry = entries.nextElement();
                            if (entry.isDirectory()) continue;
                            String name = entry.getName();
                            if (name.startsWith("lib/" + stagedAbi + "/")) {
                                byte[] content = readAll(inspect.getInputStream(entry));
                                installNative(nativeDir, nativeNames, signedDigests, name, content);
                                Arrays.fill(content, (byte) 0);
                            }
                        }
                    }
                    packages.add(bundlePack);
                    assetPacks.add(bundlePack);
                    android.util.Log.i("CapabilityBootstrap", "staged " + id + " in "
                            + (android.os.SystemClock.elapsedRealtime() - stageStarted) + " ms");
                }
                installedCapabilities.add(id);
                if (extensions.contains(id)) extensionIds.add(id);
                return null;
                }));
            }
            stagingPool.shutdown();
            for (java.util.concurrent.Future<?> task : stagingTasks) {
                try {
                    task.get();
                } catch (java.util.concurrent.ExecutionException error) {
                    Throwable cause = error.getCause();
                    stagingFailure.compareAndSet(null, cause instanceof Exception ? (Exception) cause
                            : new SecurityException(String.valueOf(cause)));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
            if (stagingFailure.get() != null) throw stagingFailure.get();
            // A removed plugin must not leave loadable native libraries behind.
            File[] cachedLibraries = nativeDir.listFiles();
            if (cachedLibraries != null) for (File file : cachedLibraries) {
                if (!nativeNames.contains(file.getName()) && !file.delete()) throw new IOException("Cannot remove stale native library");
            }
        } finally { Arrays.fill(identifier, (byte) 0); }
        ClassLoader host = context.getClassLoader();
        long attachStarted = android.os.SystemClock.elapsedRealtime();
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
        for (File pack : assetPacks) {
            if ((Integer) addPath.invoke(merged, pack.getAbsolutePath()) == 0) throw new IOException("Cannot mount capability assets");
        }
        assets = merged;
        hostContext = context;
        capabilityCodeDir = codeDir;
        capabilityNativeDir = nativeDir;
        android.util.Log.i("CapabilityBootstrap", "attached code+assets in "
                + (android.os.SystemClock.elapsedRealtime() - attachStarted) + " ms");
        {
            // The runtime has mapped the staged code; nothing readable should remain on the disk.
            File[] staged = codeDir.listFiles();
            if (staged != null) for (File file : staged) {
                if (!file.delete()) android.util.Log.w("CapabilityBootstrap", "Cannot remove staged code " + file.getName());
            }
            codeDir.delete();
        }
        installed = true;
        android.util.Log.i("CapabilityBootstrap", "Loaded " + installedCapabilities + " in "
                + (android.os.SystemClock.elapsedRealtime() - started) + " ms");
    }

    private static Object pathList(ClassLoader loader) throws Exception {
        Field field = BaseDexClassLoader.class.getDeclaredField("pathList");
        field.setAccessible(true);
        return field.get(loader);
    }

    private static Object elementsOf(Object paths, String name) throws Exception {        Field field = paths.getClass().getDeclaredField(name);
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

    private static String cachedGuardDigest;

    private static String guardDigest(Context context, String abi) throws Exception {
        if (cachedGuardDigest != null) return cachedGuardDigest;
        try (ZipFile apk = new ZipFile(context.getApplicationInfo().sourceDir)) {
            ZipEntry entry = apk.getEntry("lib/" + abi + "/libmobile_guard.so");
            if (entry == null) throw new SecurityException("Missing guard library");
            try (InputStream stream = apk.getInputStream(entry)) {
                cachedGuardDigest = digest(stream);
            }
        }
        return cachedGuardDigest;
    }

    /** Native decrypts straight to a staged file; Java never sees the payload bytes. */
    private static File decrypt(Context context, File pluginFile, JSONObject plugin, JSONObject manifest, String id,
                               String abi, String keyId, byte[] manifestBytes, byte[] signature, File codeDir) throws Exception {
        byte[] sealed;
        try (ZipFile externalZip = new ZipFile(pluginFile)) { sealed = read(externalZip, "payload.kpg"); }
        if (sealed.length != plugin.getLong("size") || !hex(sha(sealed)).equals(plugin.getString("sha256"))) {
            throw new SecurityException("Modified capability pack");
        }
        String guardDigest = manifest.getString("guardSha256");
        if (!guardDigest.equals(guardDigest(context, abi))) throw new SecurityException("Guard library mismatch");
        String aad = context.getPackageName() + "|plugin-v2|" + id + "|" + abi + "|" + keyId + "|" + guardDigest;
        File staged = new File(codeDir, id + "-" + abi + ".part");
        String written = NativeIdentity.INSTANCE.decryptPayloadToFile(context, id, abi, plugin.getString("plainSha256"),
                Base64.decode(plugin.getString("iv"), Base64.DEFAULT), sealed, aad, staged.getAbsolutePath(),
                manifestBytes, signature);
        if (written == null) throw new SecurityException("Plugin payload verification failed");
        if (!hash(staged).equals(plugin.getString("plainSha256"))) {
            staged.delete();
            throw new SecurityException("Invalid decrypted capability");
        }
        return staged;
    }

    private static void installNative(File nativeDir, Set<String> nativeNames, Map<String, String> signedDigests, String path, byte[] content) throws Exception {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (!name.matches("lib[A-Za-z0-9_+.-]+\\.so") || !nativeNames.add(name)) throw new SecurityException("Invalid native dependency");
        String expected = signedDigests.get(path);
        if (expected == null) throw new SecurityException("Unlisted native dependency");
        File target = new File(nativeDir, name);
        if (!target.isFile() || !hash(target).equals(expected)) {
            atomicWrite(target, new ByteArrayInputStream(content));
            if (!hash(target).equals(expected)) throw new SecurityException("Invalid native dependency");
        }
    }

    private static void deleteTree(File target) {
        File[] children = target.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        target.delete();
    }

    private static byte[] readAll(InputStream stream) throws IOException {        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        int count;
        while ((count = stream.read(buffer)) != -1) result.write(buffer, 0, count);
        return result.toByteArray();
    }

    private static void atomicWrite(File target, InputStream stream) throws IOException {        File temporary = File.createTempFile("install-", ".tmp", target.getParentFile());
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

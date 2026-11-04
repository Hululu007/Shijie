#include <jni.h>
#include <cstring>

#ifndef MOBILE_RELEASE_CERTIFICATE_SHA256
#define MOBILE_RELEASE_CERTIFICATE_SHA256 ""
#endif
#ifndef MOBILE_PAYLOAD_SEED
#define MOBILE_PAYLOAD_SEED ""
#endif

// Read identity through Android directly; do not accept a caller-supplied certificate digest.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_github_tvbox_osc_mobile_security_NativeIdentity_verify(JNIEnv *env, jobject, jobject context) {
    if (env->PushLocalFrame(32) != JNI_OK) return JNI_FALSE;
    bool valid = false;
    do {
        jclass contextClass = env->FindClass("android/content/Context");
        jmethodID getName = env->GetMethodID(contextClass, "getPackageName", "()Ljava/lang/String;");
        auto name = static_cast<jstring>(env->CallObjectMethod(context, getName));
        if (env->ExceptionCheck() || !name) break;
        const char *packageName = env->GetStringUTFChars(name, nullptr);
        if (!packageName) break;
        bool nameMatches = std::strcmp(packageName, "com.koreplay.mobile") == 0;
        env->ReleaseStringUTFChars(name, packageName);
        if (!nameMatches) break;
        jmethodID getManager = env->GetMethodID(contextClass, "getPackageManager", "()Landroid/content/pm/PackageManager;");
        jobject manager = env->CallObjectMethod(context, getManager);
        jclass managerClass = env->FindClass("android/content/pm/PackageManager");
        jmethodID getInfo = env->GetMethodID(managerClass, "getPackageInfo", "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;");
        // GET_SIGNATURES also works on API 26/27, and is sufficient for the pinned single issuer.
        jobject info = env->CallObjectMethod(manager, getInfo, name, 64);
        if (env->ExceptionCheck() || !info) break;
        jclass infoClass = env->FindClass("android/content/pm/PackageInfo");
        jfieldID signaturesField = env->GetFieldID(infoClass, "signatures", "[Landroid/content/pm/Signature;");
        auto signatures = static_cast<jobjectArray>(env->GetObjectField(info, signaturesField));
        if (!signatures || env->GetArrayLength(signatures) != 1) break;
        jobject signature = env->GetObjectArrayElement(signatures, 0);
        jclass signatureClass = env->FindClass("android/content/pm/Signature");
        jmethodID toBytes = env->GetMethodID(signatureClass, "toByteArray", "()[B");
        auto encoded = static_cast<jbyteArray>(env->CallObjectMethod(signature, toBytes));
        jclass digestClass = env->FindClass("java/security/MessageDigest");
        jmethodID getDigest = env->GetStaticMethodID(digestClass, "getInstance", "(Ljava/lang/String;)Ljava/security/MessageDigest;");
        jobject digest = env->CallStaticObjectMethod(digestClass, getDigest, env->NewStringUTF("SHA-256"));
        jmethodID hash = env->GetMethodID(digestClass, "digest", "([B)[B");
        auto result = static_cast<jbyteArray>(env->CallObjectMethod(digest, hash, encoded));
        if (env->ExceptionCheck() || !result || env->GetArrayLength(result) != 32) break;
        unsigned char bytes[32];
        env->GetByteArrayRegion(result, 0, 32, reinterpret_cast<jbyte *>(bytes));
        char hex[65];
        const char *alphabet = "0123456789abcdef";
        for (int i = 0; i < 32; ++i) { hex[i * 2] = alphabet[bytes[i] >> 4]; hex[i * 2 + 1] = alphabet[bytes[i] & 15]; }
        hex[64] = 0;
        valid = std::strcmp(hex, MOBILE_RELEASE_CERTIFICATE_SHA256) == 0;
    } while (false);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->PopLocalFrame(nullptr);
    return valid ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_github_tvbox_osc_mobile_security_NativeIdentity_payloadKey(JNIEnv *env, jobject self, jobject context) {
    if (!Java_com_github_tvbox_osc_mobile_security_NativeIdentity_verify(env, self, context)) return nullptr;
    jclass digestClass = env->FindClass("java/security/MessageDigest");
    jmethodID getDigest = env->GetStaticMethodID(digestClass, "getInstance", "(Ljava/lang/String;)Ljava/security/MessageDigest;");
    jobject digest = env->CallStaticObjectMethod(digestClass, getDigest, env->NewStringUTF("SHA-256"));
    const char material[] = MOBILE_PAYLOAD_SEED MOBILE_RELEASE_CERTIFICATE_SHA256;
    jbyteArray bytes = env->NewByteArray(sizeof(material) - 1);
    env->SetByteArrayRegion(bytes, 0, sizeof(material) - 1, reinterpret_cast<const jbyte *>(material));
    jmethodID hash = env->GetMethodID(digestClass, "digest", "([B)[B");
    return static_cast<jbyteArray>(env->CallObjectMethod(digest, hash, bytes));
}

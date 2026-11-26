package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.Log
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/** 连接状态，账号页按它渲染 */
sealed interface TraktAuthState {
    data object Disconnected : TraktAuthState

    /** 已打开外部浏览器授权页，等它跳回来 */
    data class AwaitingBrowser(val startedAt: Long) : TraktAuthState

    /** 设备码授权：在任意设备打开 [verificationUrl] 输入 [userCode] */
    data class DeviceCode(val userCode: String, val verificationUrl: String, val expiresAt: Long) : TraktAuthState

    /** 拿到授权码 / 设备已确认，正在换令牌 */
    data object Exchanging : TraktAuthState

    data class Connected(val user: TraktUser) : TraktAuthState

    /** 没连上；[message] 给用户看 */
    data class Failed(val message: String) : TraktAuthState
}

/**
 * Trakt 授权。
 *
 * 主流程：外部浏览器 + 授权码 + PKCE（S256），不用 Client Secret。
 *   App 打开 auth.trakt.tv/oauth/authorize → 用户登录、允许 → Trakt 跳到网站回调页 →
 *   回调页跳 koreplay://trakt/callback?code&state → 本体 OAuthCallbackActivity → MainActivity →
 *   [handleCallback] 校验 state，用 code + code_verifier 换令牌。
 * 备选：设备码（电视盒子、浏览器跳不回来时）。
 *
 * code_verifier / state 存在本地 15 分钟：国产机在浏览器里停久了 App 常被回收，冷启动回来也能接上。
 * 刷新令牌每次刷新都会轮换，刷新串行执行，并发请求等同一次刷新的结果。
 */
object TraktAuth {

    private const val TAG = "TraktAuth"
    private const val KEY_TOKENS = "trakt_tokens"
    private const val KEY_USER = "trakt_user"
    private const val KEY_PENDING = "trakt_pending_auth"
    private const val PENDING_TTL = 15 * 60_000L
    /** 到期前这么久就主动刷新 */
    private const val REFRESH_MARGIN = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val random = SecureRandom()
    private var deviceJob: Job? = null

    @Volatile private var tokens: TraktTokens? = null

    private val _state = MutableStateFlow<TraktAuthState>(TraktAuthState.Disconnected)
    val state: StateFlow<TraktAuthState> = _state.asStateFlow()

    val isConnected: Boolean get() = tokens != null

    val user: TraktUser? get() = (state.value as? TraktAuthState.Connected)?.user ?: loadUser()

    /** 插件注册时调用一次：读回已保存的令牌和账号 */
    fun init() {
        tokens = runCatching { TraktTokens.fromJson(JSONObject(Hawk.get(KEY_TOKENS, "{}"))) }.getOrNull()
        _state.value = if (tokens != null) {
            TraktAuthState.Connected(loadUser() ?: TraktUser("", null, null, false, null))
        } else {
            TraktAuthState.Disconnected
        }
    }

    // ------------------------------------------------------------ 浏览器授权

    /** 打开外部浏览器授权页（优先 Custom Tab，不支持时就是系统默认浏览器） */
    fun startBrowserLogin(context: Context) {
        deviceJob?.cancel()
        val verifier = randomToken(64)
        val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        // 回调页按前缀决定跳 koreplay-debug:// 还是 koreplay://
        val prefix = if (context.packageName.endsWith(".debug")) "kd." else "kr."
        val state = prefix + randomToken(18)
        savePending(verifier, state)
        val uri = Uri.parse("${TraktConfig.AUTH_BASE}/oauth/authorize").buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", TraktConfig.clientId)
            .appendQueryParameter("redirect_uri", TraktConfig.REDIRECT_URI)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
        if (openBrowser(context, uri)) {
            _state.value = TraktAuthState.AwaitingBrowser(System.currentTimeMillis())
        } else {
            clearPending()
            _state.value = TraktAuthState.Failed("没有找到可用的浏览器，可以改用「在其他设备上授权」")
        }
    }

    /** 本体分发的 koreplay://trakt/... 回调 */
    fun handleCallback(uri: Uri): Boolean {
        if (uri.path?.trimEnd('/')?.endsWith("/callback") != true) return false
        complete(uri.getQueryParameter("code"), uri.getQueryParameter("state"), uri.getQueryParameter("error"), uri.getQueryParameter("error_description"))
        return true
    }

    /**
     * 跳不回来时的兜底：用户在回调页点「复制授权链接」（或直接复制地址栏），回到 App 粘贴。
     * 返回 false 表示文本里没有授权码。
     */
    fun completeFromLink(text: String?): Boolean {
        val raw = text?.trim().orEmpty()
        val link = Regex("""(https?|koreplay(-debug)?)://\S+""").find(raw)?.value ?: return false
        val uri = runCatching { Uri.parse(link) }.getOrNull() ?: return false
        val code = uri.getQueryParameter("code")
        val error = uri.getQueryParameter("error")
        if (code.isNullOrEmpty() && error.isNullOrEmpty()) return false
        complete(code, uri.getQueryParameter("state"), error, uri.getQueryParameter("error_description"))
        return true
    }

    private fun complete(code: String?, state: String?, error: String?, errorDescription: String?) {
        val pending = loadPending()
        if (!error.isNullOrEmpty()) {
            clearPending()
            _state.value = TraktAuthState.Failed(if (error == "access_denied") "你在 Trakt 页面上取消了授权" else errorDescription ?: "授权没有完成：$error")
            return
        }
        when {
            code.isNullOrEmpty() -> fail("回调里没有授权码，请重新连接")
            pending == null -> fail("授权已过期（超过 15 分钟），请重新连接")
            state != pending.second -> fail("授权校验没通过，请重新连接")
            else -> {
                _state.value = TraktAuthState.Exchanging
                scope.launch {
                    try {
                        val body = JSONObject()
                            .put("code", code)
                            .put("client_id", TraktConfig.clientId)
                            .put("redirect_uri", TraktConfig.REDIRECT_URI)
                            .put("grant_type", "authorization_code")
                            .put("code_verifier", pending.first)
                        val response = TraktHttp.send("POST", "/oauth/token", body)
                        clearPending()
                        val granted = if (response.ok) TraktTokens.fromTokenResponse(response.json()) else null
                        if (granted == null) fail("换取令牌失败：${response.message()}") else onGranted(granted)
                    } catch (e: TraktException) {
                        fail(e.message ?: "连接 Trakt 失败")
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ 设备码

    /** 设备码授权：显示一串码，在任意设备打开 trakt.tv/activate 输入 */
    fun startDeviceLogin() {
        deviceJob?.cancel()
        clearPending()
        _state.value = TraktAuthState.Exchanging
        deviceJob = scope.launch {
            try {
                val response = TraktHttp.send("POST", "/oauth/device/code", JSONObject().put("client_id", TraktConfig.clientId))
                if (!response.ok) return@launch fail("获取设备码失败：${response.message()}")
                val json = response.json()
                val deviceCode = json.optString("device_code")
                val expiresAt = System.currentTimeMillis() + json.optLong("expires_in", 600) * 1000
                var interval = json.optLong("interval", 5).coerceAtLeast(1)
                _state.value = TraktAuthState.DeviceCode(
                    userCode = json.optString("user_code"),
                    verificationUrl = json.optString("verification_url").ifBlank { "${TraktConfig.AUTH_BASE}/activate" },
                    expiresAt = expiresAt,
                )
                while (isActive && System.currentTimeMillis() < expiresAt) {
                    delay(interval * 1000)
                    val poll = TraktHttp.send("POST", "/oauth/device/token", JSONObject().put("code", deviceCode).put("client_id", TraktConfig.clientId))
                    when (poll.code) {
                        200 -> {
                            val granted = TraktTokens.fromTokenResponse(poll.json()) ?: return@launch fail("换取令牌失败")
                            _state.value = TraktAuthState.Exchanging
                            onGranted(granted)
                            return@launch
                        }
                        400 -> Unit // 用户还没输入
                        429 -> interval += 1
                        404 -> return@launch fail("设备码无效，请重新获取")
                        409 -> return@launch fail("这个设备码已经用过了")
                        410 -> return@launch fail("设备码过期了，请重新获取")
                        418 -> return@launch fail("你拒绝了授权")
                        else -> if (poll.code >= 500 || poll.code == 0) Unit else return@launch fail(poll.message())
                    }
                }
                if (isActive && _state.value is TraktAuthState.DeviceCode) fail("设备码过期了，请重新获取")
            } catch (e: TraktException) {
                fail(e.message ?: "连接 Trakt 失败")
            }
        }
    }

    /** 放弃正在进行的授权 */
    fun cancelLogin() {
        deviceJob?.cancel()
        clearPending()
        _state.value = if (tokens != null) TraktAuthState.Connected(loadUser() ?: TraktUser("", null, null, false, null)) else TraktAuthState.Disconnected
    }

    // ------------------------------------------------------------ 令牌

    private suspend fun onGranted(granted: TraktTokens) {
        saveTokens(granted)
        val account = runCatching { fetchUser() }.onFailure { Log.w(TAG, "读取账号失败: ${it.message}") }.getOrNull()
        _state.value = TraktAuthState.Connected(account ?: TraktUser("", null, null, false, null))
        TraktSync.onConnected()
    }

    /** 有效的访问令牌；快过期时先刷新。没连接返回 null */
    internal suspend fun accessToken(): String? {
        val current = tokens ?: return null
        if (current.expiresAt - System.currentTimeMillis() > REFRESH_MARGIN) return current.access
        return refresh(current.access)
    }

    /** 请求被 401 时调用：别人已经刷新过就直接用新的 */
    internal suspend fun refreshAfterUnauthorized(stale: String?): String? = refresh(stale, force = true)

    private suspend fun refresh(stale: String?, force: Boolean = false): String? = refreshMutex.withLock {
        val current = tokens ?: return@withLock null
        val fresh = current.expiresAt - System.currentTimeMillis() > REFRESH_MARGIN
        if (current.access != stale && fresh) return@withLock current.access
        if (!force && fresh) return@withLock current.access
        val body = JSONObject()
            .put("refresh_token", current.refresh)
            .put("client_id", TraktConfig.clientId)
            .put("redirect_uri", TraktConfig.REDIRECT_URI)
            .put("grant_type", "refresh_token")
        val response = TraktHttp.send("POST", "/oauth/token", body)
        val next = if (response.ok) TraktTokens.fromTokenResponse(response.json()) else null
        when {
            next != null -> {
                // 刷新令牌已轮换，旧的作废：立即整组落盘
                saveTokens(if (next.refresh.isEmpty()) next.copy(refresh = current.refresh) else next)
                next.access
            }
            response.code in 400..403 -> {
                Log.w(TAG, "刷新令牌被拒: ${response.code} ${response.body.take(200)}")
                clearTokens()
                _state.value = TraktAuthState.Failed("Trakt 授权已失效（可能在 Trakt 上撤销了授权），请重新连接")
                TraktSync.onDisconnected()
                null
            }
            // 网络或服务端问题：保留令牌，下次再试
            else -> throw TraktException(response.code, response.message())
        }
    }

    /** 重新读账号（头像、VIP、待看上限） */
    suspend fun fetchUser(): TraktUser {
        val response = TraktHttp.require("GET", "/users/settings")
        val account = TraktUser.fromSettings(response.json())
        Hawk.put(KEY_USER, account.toJson().toString())
        if (tokens != null) _state.value = TraktAuthState.Connected(account)
        return account
    }

    /** 断开：先清本地（立即生效），再通知 Trakt 撤销令牌 */
    suspend fun disconnect() {
        val current = tokens
        deviceJob?.cancel()
        clearTokens()
        Hawk.delete(KEY_USER)
        _state.value = TraktAuthState.Disconnected
        TraktSync.onDisconnected()
        if (current != null) {
            runCatching {
                TraktHttp.send("POST", "/oauth/revoke", JSONObject().put("token", current.access).put("client_id", TraktConfig.clientId))
            }
        }
    }

    // ------------------------------------------------------------ 存取

    private fun fail(message: String) {
        _state.value = TraktAuthState.Failed(message)
    }

    private fun saveTokens(value: TraktTokens) {
        tokens = value
        Hawk.put(KEY_TOKENS, value.toJson().toString())
    }

    private fun clearTokens() {
        tokens = null
        Hawk.delete(KEY_TOKENS)
    }

    private fun loadUser(): TraktUser? =
        runCatching { TraktUser.fromJson(JSONObject(Hawk.get(KEY_USER, ""))) }.getOrNull()?.takeIf { it.username.isNotEmpty() }

    private fun savePending(verifier: String, state: String) {
        Hawk.put(KEY_PENDING, JSONObject().put("verifier", verifier).put("state", state).put("at", System.currentTimeMillis()).toString())
    }

    /** (verifier, state)；过期返回 null */
    private fun loadPending(): Pair<String, String>? {
        val json = runCatching { JSONObject(Hawk.get(KEY_PENDING, "")) }.getOrNull() ?: return null
        if (System.currentTimeMillis() - json.optLong("at") > PENDING_TTL) return null
        val verifier = json.optString("verifier")
        val state = json.optString("state")
        return if (verifier.isEmpty() || state.isEmpty()) null else verifier to state
    }

    private fun clearPending() = Hawk.delete(KEY_PENDING)

    private fun randomToken(bytes: Int): String = ByteArray(bytes).also(random::nextBytes).let(::base64Url)

    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    /** Custom Tab 不依赖 androidx.browser：带上 SESSION extra 支持的浏览器就会以 Custom Tab 打开 */
    private fun openBrowser(context: Context, uri: Uri): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
            putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
            // 关掉 Custom Tab 自带的分享按钮
            putExtra("androidx.browser.customtabs.extra.SHARE_STATE", 2)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "没有浏览器: ${e.message}")
            false
        }
    }
}

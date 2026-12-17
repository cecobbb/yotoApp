package com.yotomaker.app.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import kotlin.coroutines.resume

/**
 * Token provider consumed by authenticated network interceptors.
 */
interface AuthTokenProvider {
    suspend fun getValidAccessToken(): Result<String>
    suspend fun forceRefreshAccessToken(): Result<String>
    fun invalidateSession() {}
}

/**
 * Pure-Kotlin specification of the Yoto OAuth2 + PKCE authorization request.
 */
data class YotoAuthRequestSpec(
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val clientId: String,
    val redirectUri: String,
    val audience: String,
    val scopes: List<String>,
    val codeChallengeMethod: String,
)

/**
 * Persistence contract for serialized OAuth [AuthState] JSON.
 */
interface AuthStateStorage {
    fun readAuthStateJson(): String?
    fun writeAuthStateJson(json: String?)
}

/**
 * [EncryptedSharedPreferences]-backed storage for Yoto OAuth tokens.
 */
class EncryptedAuthStateStorage(
    context: Context,
) : AuthStateStorage {
    private val settingsStorage = EncryptedSettingsStorage(
        context = context,
        prefsFileName = PREFS_FILE_NAME,
    )

    override fun readAuthStateJson(): String? =
        settingsStorage.getString(KEY_AUTH_STATE_JSON, "").takeIf { it.isNotEmpty() }

    override fun writeAuthStateJson(json: String?) {
        settingsStorage.putString(KEY_AUTH_STATE_JSON, json.orEmpty())
    }

    companion object {
        private const val PREFS_FILE_NAME = "yoto_maker_auth_state"
        private const val KEY_AUTH_STATE_JSON = "auth_state_json"
    }
}

/**
 * Manages OAuth 2.0 Authorization Code + PKCE (`S256`) login, encrypted [AuthState] storage,
 * and serialized token refresh for `yoto.dev`.
 */
class YotoAuthManager(
    private val storage: AuthStateStorage,
    private val appContext: Context? = null,
) : AuthTokenProvider {

    constructor(context: Context) : this(
        storage = EncryptedAuthStateStorage(context.applicationContext ?: context),
        appContext = context.applicationContext ?: context,
    )

    private val mutex = Mutex()
    private val stateSyncLock = Any()
    private var authState: AuthState? = loadAuthState()
    private val _isSignedIn = MutableStateFlow(authState?.isAuthorized == true)
    val isSignedIn: StateFlow<Boolean> = _isSignedIn.asStateFlow()

    @Volatile
    private var authService: AuthorizationService? = null

    fun buildAuthorizationRequestSpec(clientId: String): YotoAuthRequestSpec {
        val cleanClientId = clientId.trim()
        require(cleanClientId.isNotEmpty()) {
            "Моля, въведете валиден client_id от dashboard.yoto.dev в Настройки."
        }
        return YotoAuthRequestSpec(
            authorizationEndpoint = AUTH_ENDPOINT,
            tokenEndpoint = TOKEN_ENDPOINT,
            clientId = cleanClientId,
            redirectUri = REDIRECT_URI,
            audience = AUDIENCE,
            scopes = SCOPES,
            codeChallengeMethod = CODE_CHALLENGE_METHOD,
        )
    }

    fun buildAuthorizationIntent(clientId: String): Intent {
        val spec = buildAuthorizationRequestSpec(clientId)
        val service = requireAuthService()
        val serviceConfig = AuthorizationServiceConfiguration(
            Uri.parse(spec.authorizationEndpoint),
            Uri.parse(spec.tokenEndpoint),
        )
        val request = AuthorizationRequest.Builder(
            serviceConfig,
            spec.clientId,
            ResponseTypeValues.CODE,
            Uri.parse(spec.redirectUri),
        )
            .setScopes(spec.scopes)
            .setNonce(null)
            .setAdditionalParameters(mapOf("audience" to spec.audience))
            .build()
        return service.getAuthorizationRequestIntent(request)
    }

    suspend fun handleAuthorizationResponse(intent: Intent?): Result<Unit> = mutex.withLock {
        if (intent == null) {
            return@withLock Result.failure(
                IllegalStateException("Входът в Yoto беше отменен."),
            )
        }
        val response = AuthorizationResponse.fromIntent(intent)
        val exception = AuthorizationException.fromIntent(intent)
        if (exception != null) {
            return@withLock Result.failure(
                IllegalStateException(
                    "Грешка при вход с Yoto: ${exception.errorDescription ?: exception.error ?: exception.localizedMessage}",
                    exception,
                ),
            )
        }
        if (response == null) {
            return@withLock Result.failure(
                IllegalStateException("Липсва отговор за оторизация от Yoto."),
            )
        }

        val service = runCatching { requireAuthService() }.getOrElse {
            return@withLock Result.failure(it)
        }

        val nextState = AuthState(response, null)
        val tokenResult = performTokenExchange(service, response.createTokenExchangeRequest())
        return@withLock tokenResult.fold(
            onSuccess = { (tokenResponse, tokenEx) ->
                nextState.update(tokenResponse, tokenEx)
                if (tokenEx != null || !nextState.isAuthorized) {
                    Result.failure(
                        IllegalStateException(
                            "Неуспешна обмяна на Yoto токен: ${tokenEx?.errorDescription ?: tokenEx?.localizedMessage ?: "неизвестна грешка"}",
                            tokenEx,
                        ),
                    )
                } else {
                    persistState(nextState)
                    Result.success(Unit)
                }
            },
            onFailure = { error ->
                Result.failure(error)
            },
        )
    }

    override suspend fun getValidAccessToken(): Result<String> = mutex.withLock {
        val state = synchronized(stateSyncLock) { authState }
        if (state == null || !state.isAuthorized) {
            return@withLock Result.failure(
                IllegalStateException("Не сте влезли в Yoto акаунта си. Отворете Настройки."),
            )
        }
        if (!state.needsTokenRefresh) {
            val accessToken = state.accessToken
            if (!accessToken.isNullOrBlank()) {
                return@withLock Result.success(accessToken)
            }
        }
        return@withLock refreshLocked(state)
    }

    override suspend fun forceRefreshAccessToken(): Result<String> = mutex.withLock {
        val state = synchronized(stateSyncLock) { authState }
        if (state == null || !state.isAuthorized) {
            return@withLock Result.failure(
                IllegalStateException("Не сте влезли в Yoto акаунта си. Отворете Настройки."),
            )
        }
        return@withLock refreshLocked(state)
    }

    override fun invalidateSession() {
        signOut()
    }

    fun signOut() {
        persistState(null)
    }

    private suspend fun refreshLocked(state: AuthState): Result<String> {
        if (state.refreshToken.isNullOrBlank()) {
            persistState(null)
            return Result.failure(
                IllegalStateException("Сесията с Yoto изтече и липсва refresh token. Влезте отново в Настройки."),
            )
        }
        val service = runCatching { requireAuthService() }.getOrElse {
            return Result.failure(it)
        }
        val refreshRequest = runCatching { state.createTokenRefreshRequest() }.getOrElse {
            return Result.failure(
                IllegalStateException("Неуспешно обновяване на Yoto сесията. Влезте отново.", it),
            )
        }
        val (tokenResponse, tokenEx) = performTokenExchange(service, refreshRequest).getOrElse {
            return Result.failure(it)
        }
        // Do not overwrite if user explicitly signed out while the network call was in-flight
        val stillSignedIn = synchronized(stateSyncLock) { authState != null }
        if (!stillSignedIn) {
            return Result.failure(
                IllegalStateException("Сесията беше прекъсната след изход от Yoto."),
            )
        }
        state.update(tokenResponse, tokenEx)
        if (tokenEx != null || !state.isAuthorized || state.accessToken.isNullOrBlank()) {
            if (tokenEx?.type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR) {
                persistState(null)
            } else {
                persistState(state)
            }
            return Result.failure(
                IllegalStateException(
                    "Сесията с Yoto изтече. Моля, влезте отново в Настройки.",
                    tokenEx,
                ),
            )
        }
        persistState(state)
        return Result.success(state.accessToken!!)
    }

    private suspend fun performTokenExchange(
        service: AuthorizationService,
        request: TokenRequest,
    ): Result<Pair<TokenResponse?, AuthorizationException?>> = suspendCancellableCoroutine { cont ->
        service.performTokenRequest(request) { response, ex ->
            if (cont.isActive) {
                cont.resume(Result.success(response to ex))
            }
        }
    }

    private fun requireAuthService(): AuthorizationService {
        val existing = authService
        if (existing != null) return existing
        val ctx = appContext ?: error("AuthorizationService requires an Android Context.")
        return AuthorizationService(ctx).also { authService = it }
    }

    private fun loadAuthState(): AuthState? {
        val raw = storage.readAuthStateJson() ?: return null
        return runCatching { AuthState.jsonDeserialize(raw) }.getOrNull()
    }

    private fun persistState(state: AuthState?) {
        synchronized(stateSyncLock) {
            authState = state
            storage.writeAuthStateJson(state?.jsonSerializeString())
            _isSignedIn.value = state?.isAuthorized == true
        }
    }

    companion object {
        const val AUTH_ENDPOINT = "https://login.yotoplay.com/authorize"
        const val TOKEN_ENDPOINT = "https://login.yotoplay.com/oauth/token"
        const val REDIRECT_URI = "yotoapp://oauth/callback"
        const val AUDIENCE = "https://api.yotoplay.com"
        const val CODE_CHALLENGE_METHOD = "S256"
        val SCOPES = listOf("user:content:manage", "family:library:view", "offline_access")
    }
}

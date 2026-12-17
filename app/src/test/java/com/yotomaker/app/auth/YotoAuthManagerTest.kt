package com.yotomaker.app.auth

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YotoAuthManagerTest {

    private class InMemoryAuthStateStorage : AuthStateStorage {
        var json: String? = null
        override fun readAuthStateJson(): String? = json
        override fun writeAuthStateJson(json: String?) {
            this.json = json
        }
    }

    @Test
    fun `buildAuthorizationRequestSpec configures Yoto OAuth2 PKCE S256 and scopes`() {
        val manager = YotoAuthManager(storage = InMemoryAuthStateStorage())

        val spec = manager.buildAuthorizationRequestSpec("  test-client-id-123  ")

        assertEquals("https://login.yotoplay.com/authorize", spec.authorizationEndpoint)
        assertEquals("https://login.yotoplay.com/oauth/token", spec.tokenEndpoint)
        assertEquals("test-client-id-123", spec.clientId)
        assertEquals("yotoapp://oauth/callback", spec.redirectUri)
        assertEquals("https://api.yotoplay.com", spec.audience)
        assertEquals("S256", spec.codeChallengeMethod)
        assertTrue(spec.scopes.containsAll(listOf("user:content:manage", "family:library:view", "offline_access")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildAuthorizationRequestSpec rejects blank clientId`() {
        val manager = YotoAuthManager(storage = InMemoryAuthStateStorage())
        manager.buildAuthorizationRequestSpec("   ")
    }

    @Test
    fun `getValidAccessToken and forceRefreshAccessToken fail cleanly when not signed in`() = runTest {
        val manager = YotoAuthManager(storage = InMemoryAuthStateStorage())

        assertFalse(manager.isSignedIn.value)
        val validResult = manager.getValidAccessToken()
        val refreshResult = manager.forceRefreshAccessToken()

        assertTrue(validResult.isFailure)
        assertTrue(refreshResult.isFailure)
        assertTrue(validResult.exceptionOrNull()?.message.orEmpty().contains("Yoto"))
    }
}

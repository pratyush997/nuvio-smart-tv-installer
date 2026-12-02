// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class SamsungSessionTest {
    private var now = Instant.parse("2026-11-11T10:00:00Z")
    private val session = SamsungSession(Duration.ofHours(1), clock = { now })
    private val events = object : InstallerEvents {
        val lines = ArrayList<String>()
        override fun log(level: LogLevel, text: String) { lines += text }
    }
    private fun access(token: String) = SamsungAccess(token, "user", "user@example.com")

    @Test
    fun remembersForAnHourOnly() {
        val first = access("a")
        session.remember(first)
        now = now.plus(Duration.ofMinutes(59))
        assertSame(first, session.current())
        now = now.plus(Duration.ofMinutes(1))
        assertNull(session.current())
    }

    @Test
    fun reportsWhenTheSignInExpires() {
        assertNull(session.expiresAt())
        val start = now
        session.remember(access("a"))
        assertEquals(start.plus(Duration.ofHours(1)), session.expiresAt())
        now = now.plus(Duration.ofHours(1))
        assertNull(session.expiresAt())
        session.remember(access("b"))
        session.forget()
        assertNull(session.expiresAt())
    }

    private class MemoryStore : SignInStore {
        var text: String? = null
        override fun load() = text
        override fun save(text: String) { this.text = text }
        override fun clear() { text = null }
    }

    @Test
    fun usesSamsungsTokenLifetimeMinusAMargin() {
        session.remember(SamsungAccess("t", "u", "e", expiresInSeconds = 86_400))
        assertEquals(now.plus(Duration.ofDays(1)).minus(SamsungSession.MARGIN), session.expiresAt())
        // A lifetime shorter than the margin still lasts a minute.
        session.remember(SamsungAccess("t", "u", "e", expiresInSeconds = 60))
        assertEquals(now.plus(Duration.ofMinutes(1)), session.expiresAt())
    }

    @Test
    fun survivesAnAppRestart() {
        val store = MemoryStore()
        SamsungSession(Duration.ofHours(1), { now }, store).remember(SamsungAccess("tok", "user", "e@x.y", expiresInSeconds = 7200))
        val restarted = SamsungSession(Duration.ofHours(1), { now }, store)
        assertEquals("tok", restarted.current()?.accessToken)
        assertEquals("user", restarted.current()?.userId)
        assertEquals(now.plus(Duration.ofHours(2)).minus(SamsungSession.MARGIN), restarted.expiresAt())
    }

    @Test
    fun expiredOrForgottenSignInIsRemovedFromTheStore() {
        val store = MemoryStore()
        val first = SamsungSession(Duration.ofHours(1), { now }, store)
        first.remember(access("a"))
        now = now.plus(Duration.ofHours(2))
        assertNull(SamsungSession(Duration.ofHours(1), { now }, store).current())
        assertNull(store.text)

        first.remember(access("b"))
        first.forget()
        assertNull(store.text)
    }

    @Test
    fun unreadableStoreIsCleared() {
        val store = MemoryStore().apply { text = "not json" }
        assertNull(SamsungSession(Duration.ofHours(1), { now }, store).current())
        assertNull(store.text)
    }

    @Test
    fun secondTvReusesTheSignIn() {
        var signIns = 0
        val used = ArrayList<String>()
        repeat(2) { tv ->
            session.withAccess(events, signIn = { signIns++; access("token") }) { used += "${it.accessToken}-tv$tv" }
        }
        assertEquals(1, signIns)
        assertEquals(listOf("token-tv0", "token-tv1"), used)
    }

    @Test
    fun rejectedSignInFallsBackToAFreshOne() {
        session.remember(access("stale"))
        var signIns = 0
        val result = session.withAccess(events, signIn = { signIns++; access("fresh") }) {
            if (it.accessToken == "stale") throw InstallerException("Samsung author certificate request failed: HTTP 401")
            it.accessToken
        }
        assertEquals("fresh", result)
        assertEquals(1, signIns)
        assertEquals("fresh", session.current()?.accessToken)
    }

    @Test
    fun failureWithAFreshSignInIsReported() {
        val error = assertFailsWith<InstallerException> {
            session.withAccess(events, signIn = { access("fresh") }) { throw InstallerException("no network") }
        }
        assertEquals("no network", error.message)
    }

    @Test
    fun cancelledSignInIsNotRemembered() {
        assertFailsWith<InstallerException> {
            session.withAccess<Unit>(events, signIn = { throw InstallerException("Samsung sign-in was cancelled.") }) { }
        }
        assertNull(session.current())
    }

    @Test
    fun theLogSaysWhetherTheBrowserCameBackWithoutTheSignIn() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        val log = java.util.Collections.synchronizedList(ArrayList<String>())
        SamsungLoginServer(port, onEvent = { log += it }).use { server ->
            server.start()
            java.net.URL("http://127.0.0.1:$port/signin/callback?access_token=secret-token&userId=u1").readText()
            assertEquals("secret-token", server.await(5_000).accessToken)
        }
        assertEquals("The browser reached the app: GET /signin/callback, with a sign-in.", log.last())
        assertEquals(0, log.count { "secret-token" in it || "u1" in it })
    }

    @Test
    fun aSignInThatNeverArrivesSaysSo() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        val log = ArrayList<String>()
        SamsungLoginServer(port, onEvent = { log += it }).use { server ->
            server.start()
            assertEquals(true, runCatching { server.await(1_200) }.exceptionOrNull()?.message?.contains("timed out"))
        }
        assertEquals("No sign-in arrived. Times the browser reached the app: 0.", log.last())
    }

    @Test
    fun closingEndsAWaitingSignInAndRefusesNewOnes() {
        val session = SamsungSession()
        val waiting = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.CompletableFuture.supplyAsync {
            runCatching { session.signIn(SamsungLoginServer()) { waiting.countDown(); it.await() } }.exceptionOrNull()
        }
        waiting.await()
        session.close()
        assertEquals("Samsung sign-in was cancelled.", result.get(5, java.util.concurrent.TimeUnit.SECONDS)?.message)
        assertEquals(
            "Samsung sign-in was cancelled.",
            runCatching { session.signIn(SamsungLoginServer()) { it.await(1) } }.exceptionOrNull()?.message,
        )
    }
}

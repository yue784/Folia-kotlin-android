package dev.folia.domain.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRulesTest {

    private fun row(
        id: String,
        status: AccountStatus = AccountStatus.ANONYMOUS,
        requiresAccount: Boolean = true,
        configured: Boolean = true,
        canSignIn: Boolean = true,
        hydration: Hydration = Hydration.READY,
        error: String? = null,
        user: AccountUser? = null,
    ) = ProviderAccount(
        providerId = id,
        displayName = id,
        requiresAccount = requiresAccount,
        availability = Availability(configured = configured, canSignIn = canSignIn),
        status = status,
        hydration = hydration,
        error = error,
        user = user,
    )

    @Test
    fun `off beats every other fact`() {
        assertEquals(RowStatus.OFF, rowStatus(row("a", configured = false)))
        assertEquals(RowStatus.OFF, rowStatus(row("a", canSignIn = false, status = AccountStatus.AUTHENTICATED)))
    }

    @Test
    fun `accountless platform never asks for a login`() {
        assertEquals(RowStatus.ACCOUNTLESS, rowStatus(row("kugou", requiresAccount = false)))
    }

    @Test
    fun `authenticated is signed in`() {
        assertEquals(RowStatus.SIGNED_IN, rowStatus(row("n", status = AccountStatus.AUTHENTICATED)))
    }

    @Test
    fun `unknown session is checking not signed out`() {
        assertEquals(RowStatus.CHECKING, rowStatus(row("n", status = AccountStatus.UNKNOWN)))
        assertEquals(
            RowStatus.CHECKING,
            rowStatus(row("n", hydration = Hydration.LOADING)),
        )
    }

    @Test
    fun `auth required means the login ran out`() {
        assertEquals(RowStatus.RAN_OUT, rowStatus(row("n", error = AUTH_REQUIRED)))
        assertEquals(RowStatus.SIGNED_OUT, rowStatus(row("n", error = "network")))
    }

    @Test
    fun `order puts active first then signed in then ran out then registration order`() {
        val rows = listOf(
            row("kugou", requiresAccount = false),
            row("ran", error = AUTH_REQUIRED),
            row("in", status = AccountStatus.AUTHENTICATED),
            row("out1"),
            row("out2"),
        )
        assertEquals(listOf("kugou", "in", "ran", "out1", "out2"), orderRows(rows, "kugou").map { it.providerId })
        assertEquals(listOf("out2", "in", "ran", "kugou", "out1"), orderRows(rows, "out2").map { it.providerId })
    }

    @Test
    fun `row lead follows the status`() {
        assertNull(rowLeadsTo(RowStatus.OFF))
        assertEquals(RowLead.ACCOUNT, rowLeadsTo(RowStatus.SIGNED_IN))
        assertEquals(RowLead.ACCOUNTLESS, rowLeadsTo(RowStatus.ACCOUNTLESS))
        assertEquals(RowLead.SIGN_IN, rowLeadsTo(RowStatus.SIGNED_OUT))
        assertEquals(RowLead.SIGN_IN, rowLeadsTo(RowStatus.RAN_OUT))
        assertEquals(RowLead.SIGN_IN, rowLeadsTo(RowStatus.CHECKING))
    }

    @Test
    fun `logout needs a shown account`() {
        assertFalse(canLogoutProvider(null))
        assertFalse(canLogoutProvider(row("n", status = AccountStatus.AUTHENTICATED)))
        assertTrue(
            canLogoutProvider(
                row("n", status = AccountStatus.AUTHENTICATED, user = AccountUser("1", "小明")),
            ),
        )
    }

    @Test
    fun `login under way phases are the ones a close must cancel`() {
        assertTrue(isLoginUnderWay(LoginPhase.LOADING))
        assertTrue(isLoginUnderWay(LoginPhase.WAITING))
        assertTrue(isLoginUnderWay(LoginPhase.SCANNED))
        assertTrue(isLoginUnderWay(LoginPhase.CONFIRMED))
        assertTrue(isLoginUnderWay(LoginPhase.CHECKING))
        assertTrue(isLoginUnderWay(LoginPhase.RESOLVING_METHODS))
        assertFalse(isLoginUnderWay(LoginPhase.PASSWORD))
        assertFalse(isLoginUnderWay(LoginPhase.READY))
        assertFalse(isLoginUnderWay(LoginPhase.EXPIRED))
        assertFalse(isLoginUnderWay(LoginPhase.CHOOSING_METHOD))
    }

    @Test
    fun `scene follows lead then phase`() {
        assertEquals(LoginScene.NONE, loginScene(null, null, inBrowser = false, failed = false, hasLoginForm = false))
        assertEquals(
            LoginScene.ACCOUNT,
            loginScene(RowLead.ACCOUNT, null, inBrowser = false, failed = false, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.ACCOUNTLESS,
            loginScene(RowLead.ACCOUNTLESS, null, inBrowser = false, failed = false, hasLoginForm = false),
        )
        // 失败优先于阶段：失败时画的就是那一幅失败。
        assertEquals(
            LoginScene.FAILED,
            loginScene(RowLead.SIGN_IN, LoginPhase.WAITING, inBrowser = false, failed = true, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.FORM,
            loginScene(RowLead.SIGN_IN, null, inBrowser = false, failed = false, hasLoginForm = true),
        )
        assertEquals(
            LoginScene.METHODS,
            loginScene(RowLead.SIGN_IN, LoginPhase.CHOOSING_METHOD, inBrowser = false, failed = false, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.BROWSER_READY,
            loginScene(RowLead.SIGN_IN, LoginPhase.READY, inBrowser = true, failed = false, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.BROWSER,
            loginScene(RowLead.SIGN_IN, LoginPhase.WAITING, inBrowser = true, failed = false, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.CODE,
            loginScene(RowLead.SIGN_IN, LoginPhase.WAITING, inBrowser = false, failed = false, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.READING,
            loginScene(RowLead.SIGN_IN, LoginPhase.CONFIRMED, inBrowser = false, failed = false, hasLoginForm = false),
        )
        assertEquals(
            LoginScene.PREPARING,
            loginScene(RowLead.SIGN_IN, LoginPhase.LOADING, inBrowser = false, failed = false, hasLoginForm = false),
        )
    }

    @Test
    fun `password failures are told apart`() {
        assertEquals(PasswordLoginError.NETWORK, passwordErrorOf(null, null, reachedServer = false))
        // Subsonic 40 只在服务器真的回了 40 时才判密码错——网关的 401 不算。
        assertEquals(PasswordLoginError.INVALID_CREDENTIALS, passwordErrorOf(200, 40, reachedServer = true))
        assertEquals(PasswordLoginError.WEB_LOGIN_REQUIRED, passwordErrorOf(401, null, reachedServer = true))
        assertEquals(PasswordLoginError.WEB_LOGIN_REQUIRED, passwordErrorOf(403, null, reachedServer = true))
        assertEquals(PasswordLoginError.UNAVAILABLE, passwordErrorOf(404, null, reachedServer = true))
        assertEquals(PasswordLoginError.UNAVAILABLE, passwordErrorOf(503, null, reachedServer = true))
        // 200 却不是 Subsonic 的响应（比如反代返回了一张登录页）：还是密码不对。
        assertEquals(PasswordLoginError.INVALID_CREDENTIALS, passwordErrorOf(200, null, reachedServer = true))
    }
}

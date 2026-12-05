package dev.folia.domain.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginWindowMachineTest {

    /** 一个可摆布的宿主：记下窗口对它做了什么，行的状态与登录会话由测试直接改。 */
    private class FakePorts : LoginWindowMachine.Ports {
        var rows: List<ProviderAccount> = emptyList()
        var session: LoginSessionView? = null
        var playsDone: Boolean = true
        var loginFormIds: Set<String> = emptySet()

        val started = mutableListOf<String>()
        var closeLoginCount = 0
        var closeWindowCount = 0
        var setupOpenedFor: String? = null

        override fun rows(): List<ProviderAccount> = rows
        override fun login(): LoginSessionView? = session
        override fun startLogin(providerId: String) {
            started += providerId
            session = LoginSessionView(providerId, LoginPhase.LOADING)
        }

        override fun closeLogin() {
            closeLoginCount += 1
            session = null
        }

        override fun hasLoginForm(providerId: String): Boolean = providerId in loginFormIds
        override fun closeWindow() {
            closeWindowCount += 1
        }

        override fun playsDone(): Boolean = playsDone
        override fun openSetup(providerId: String) {
            setupOpenedFor = providerId
        }
    }

    private fun row(
        id: String,
        status: AccountStatus = AccountStatus.ANONYMOUS,
        requiresAccount: Boolean = true,
        error: String? = null,
        user: AccountUser? = null,
    ) = ProviderAccount(
        providerId = id,
        displayName = id,
        requiresAccount = requiresAccount,
        status = status,
        error = error,
        user = user,
    )

    private fun machine(ports: FakePorts): LoginWindowMachine = LoginWindowMachine(ports)

    @Test
    fun `choosing a signed out row starts its login`() {
        val ports = FakePorts().apply { rows = listOf(row("navidrome")) }
        val m = machine(ports)
        m.opened("navidrome")
        assertEquals(listOf("navidrome"), ports.started)
        assertEquals(RowLead.SIGN_IN, m.state.chosen?.lead)
    }

    @Test
    fun `choosing a signed in row closes any running login instead`() {
        val ports = FakePorts().apply {
            rows = listOf(row("navidrome", status = AccountStatus.AUTHENTICATED, user = AccountUser("1", "n")))
        }
        val m = machine(ports)
        m.opened("navidrome")
        assertTrue(ports.started.isEmpty())
        assertEquals(RowLead.ACCOUNT, m.state.chosen?.lead)
    }

    @Test
    fun `form platform is not started automatically`() {
        val ports = FakePorts().apply {
            rows = listOf(row("navidrome"))
            loginFormIds = setOf("navidrome")
        }
        val m = machine(ports)
        m.opened("navidrome")
        assertTrue(ports.started.isEmpty())
        assertEquals(RowLead.SIGN_IN, m.state.chosen?.lead)
    }

    @Test
    fun `not configured platform cannot be chosen`() {
        val ports = FakePorts().apply {
            rows = listOf(
                ProviderAccount(
                    providerId = "off",
                    displayName = "off",
                    availability = Availability(configured = false),
                ),
            )
        }
        val m = machine(ports)
        m.opened("off")
        assertNull(m.state.chosen)
    }

    @Test
    fun `choosing the same row again keeps the same turn`() {
        val ports = FakePorts().apply { rows = listOf(row("navidrome")) }
        val m = machine(ports)
        m.opened("navidrome")
        val turn = m.currentTurn()
        m.choose("navidrome")
        assertEquals(turn, m.currentTurn())
        assertEquals(1, ports.started.size)
    }

    @Test
    fun `closing the window cancels the login and ends the turn`() {
        val ports = FakePorts().apply { rows = listOf(row("navidrome")) }
        val m = machine(ports)
        m.opened("navidrome")
        val turn = m.currentTurn()
        m.closed()
        assertNull(ports.session)
        assertFalse(m.isCurrentTurn(turn))
    }

    @Test
    fun `a late completion from a previous turn is ignored`() {
        val ports = FakePorts().apply { rows = listOf(row("navidrome")) }
        val m = machine(ports)
        m.opened("navidrome")
        m.closed()
        m.completed("navidrome", accountRead = true)
        assertFalse(m.state.done)
        assertEquals(0, ports.closeWindowCount)
    }

    @Test
    fun `completion with motion on holds the window for the animation`() {
        val ports = FakePorts().apply {
            rows = listOf(row("navidrome"))
            playsDone = true
        }
        val m = machine(ports)
        m.opened("navidrome")
        ports.session = LoginSessionView("navidrome", LoginPhase.CONFIRMED)
        m.loginChanged()
        m.completed("navidrome", accountRead = true)
        assertTrue(m.state.done)
        assertEquals(0, ports.closeWindowCount)
        m.doneEnded()
        assertFalse(m.state.done)
    }

    @Test
    fun `completion with motion off closes at once`() {
        val ports = FakePorts().apply {
            rows = listOf(row("navidrome"))
            playsDone = false
        }
        val m = machine(ports)
        m.opened("navidrome")
        m.completed("navidrome", accountRead = true)
        assertFalse(m.state.done)
        assertEquals(1, ports.closeWindowCount)
    }

    @Test
    fun `a row turning signed in without confirmation becomes the account view`() {
        val ports = FakePorts().apply { rows = listOf(row("navidrome")) }
        val m = machine(ports)
        m.opened("navidrome")
        // 更早一次登录晚到的账号：这一行变成了已登录，但这一轮没有确认过。
        ports.rows = listOf(row("navidrome", status = AccountStatus.AUTHENTICATED, user = AccountUser("1", "n")))
        m.rowsChanged()
        assertEquals(RowLead.ACCOUNT, m.state.chosen?.lead)
        assertNull(ports.session)
    }

    @Test
    fun `confirmed row turning signed in keeps waiting for the completion`() {
        val ports = FakePorts().apply { rows = listOf(row("navidrome")) }
        val m = machine(ports)
        m.opened("navidrome")
        ports.session = LoginSessionView("navidrome", LoginPhase.CONFIRMED)
        m.loginChanged()
        ports.rows = listOf(row("navidrome", status = AccountStatus.AUTHENTICATED, user = AccountUser("1", "n")))
        m.rowsChanged()
        assertEquals(RowLead.SIGN_IN, m.state.chosen?.lead)
    }

    @Test
    fun `form submit failure discards the confirmation`() {
        val ports = FakePorts().apply {
            rows = listOf(row("navidrome"))
            loginFormIds = setOf("navidrome")
        }
        val m = machine(ports)
        m.opened("navidrome")
        val turn = m.formSubmitted("navidrome")
        m.formSubmitFailed(turn)
        ports.rows = listOf(row("navidrome", status = AccountStatus.AUTHENTICATED, user = AccountUser("1", "n")))
        m.rowsChanged()
        // 确认作废之后，这一行变成账号那一幅（不是等完成）。
        assertEquals(RowLead.ACCOUNT, m.state.chosen?.lead)
    }

    @Test
    fun `opening setup intent only fires for an already signed in row`() {
        val ports = FakePorts().apply {
            rows = listOf(row("navidrome", status = AccountStatus.AUTHENTICATED, user = AccountUser("1", "n")))
        }
        val m = machine(ports)
        m.opened("navidrome", intentSetup = true)
        assertEquals("navidrome", ports.setupOpenedFor)
    }
}

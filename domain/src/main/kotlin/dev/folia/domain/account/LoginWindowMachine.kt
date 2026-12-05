package dev.folia.domain.account

/**
 * 登录窗口背后的决定，不带 Compose（对齐 sonnet `components/login/loginHostState.ts`）。
 *
 * 只有一条规矩，叫"这一轮"：选中一行、窗口关掉、宿主卸下，都结束上一轮。一个迟到的回答
 * （切换、退出、登录完成）回来时，问它的那一轮已经结束了，就什么都不做——不关窗、不改状态。
 *
 * 登录本身（取码、轮询、失败判别）不在这里：窗口是唯一开始登录的地方，选中一行就开始，
 * 换一行、关窗就停；这里只认交进来的那几件事，所以每一种先后顺序都能在测试里摆出来。
 */

/** 一次登录会话在窗口眼里需要的最小事实（真实快照在 app 层，这里只取判据）。 */
data class LoginSessionView(
    val providerId: String,
    val phase: LoginPhase,
)

data class LoginChosen(
    val providerId: String,
    val lead: RowLead,
)

data class LoginWindowState(
    val chosen: LoginChosen? = null,
    /** 账号读到了，登录成功的动画正在放：窗口留着，到动画让它走才关。 */
    val done: Boolean = false,
)

class LoginWindowMachine(private val ports: Ports) {

    interface Ports {
        fun rows(): List<ProviderAccount>

        /** 此刻的登录会话；没有是 null。 */
        fun login(): LoginSessionView?

        /** 开始这个平台的登录（先停下正在进行的那一次）。 */
        fun startLogin(providerId: String)

        /** 停下正在进行的登录。 */
        fun closeLogin()

        /** 这个平台用表单登录：选中时不自动开始登录，窗口给表单。 */
        fun hasLoginForm(providerId: String): Boolean

        /** 关掉窗口。 */
        fun closeWindow()

        /** 读到账号之后放不放登录成功的动画：动效关着就不放，窗口当场关。 */
        fun playsDone(): Boolean

        /** 打开这个平台的配置清单。 */
        fun openSetup(providerId: String)
    }

    var state: LoginWindowState = LoginWindowState()
        private set

    private var turn: Int = 0
    private var open: Boolean = false

    /**
     * 选中的这一行的登录确认过（这一轮里）：之后它变成已登录，是这一次登录读到的账号，
     * 等完成的那一声——不然 [rowsChanged] 会先把窗口换成账号那一幅，完成被丢掉。
     */
    private var confirmedSeen: Boolean = false

    private fun set(next: LoginWindowState) {
        state = next
    }

    private fun loginFor(providerId: String): LoginSessionView? =
        ports.login()?.takeIf { it.providerId == providerId }

    /** 这个 id 是不是还在同一轮里；回调用它决定要不要作废。 */
    fun isCurrentTurn(asked: Int): Boolean = asked == turn

    fun currentTurn(): Int = turn

    /**
     * 选中一行：已登录的、不用登录的显示那一幅（正在进行的登录停下）；要登录的当场开始它的登录。
     *
     * 不能选的行、和正在登录着的那一行自己，什么都不做；登录成功的动画放着的时候也不做；
     * 窗口关着的时候也不做——关了之后再开始的登录，下一次关窗停不下它。
     */
    fun choose(providerId: String) {
        val summary = ports.rows().firstOrNull { it.providerId == providerId }
        val lead = summary?.let { rowLeadsTo(rowStatus(it)) }
        if (!open || lead == null || state.done) return
        val alreadyChosen = state.chosen
        if (alreadyChosen?.providerId == providerId && alreadyChosen.lead == lead) {
            // 已经选中、通向的也还是那一幅：什么都没有变，这一轮不结束（它等着的切换、退出回来还作数）。
            if (lead != RowLead.SIGN_IN) return
            val login = loginFor(providerId)
            if (login != null && isLoginUnderWay(login.phase)) return
        }
        turn += 1
        confirmedSeen = false
        set(LoginWindowState(chosen = LoginChosen(providerId, lead), done = false))
        if (lead == RowLead.SIGN_IN) {
            // 表单式登录平台：选中即显示表单，不自动开始登录；关掉上一个平台的扫码会话。
            if (ports.hasLoginForm(providerId)) ports.closeLogin() else ports.startLogin(providerId)
        } else {
            ports.closeLogin()
        }
    }

    /**
     * 窗口打开了一次：给了平台就选中它，没给就什么都不选、什么都不开始。
     *
     * [intentSetup] 为真而这个平台已经登录着：选中之后打开它的清单；没登录就照常登录。
     */
    fun opened(providerId: String?, intentSetup: Boolean = false) {
        turn += 1
        open = true
        confirmedSeen = false
        ports.closeLogin()
        set(LoginWindowState())
        if (providerId != null) choose(providerId)
        val openedChosen = state.chosen
        if (providerId != null && intentSetup && openedChosen?.providerId == providerId && openedChosen.lead == RowLead.ACCOUNT) {
            ports.openSetup(providerId)
        }
    }

    /** 窗口关了（不管是谁关的），或者宿主卸下了：这一轮结束，正在进行的登录停下。 */
    fun closed() {
        if (!open) return
        open = false
        turn += 1
        ports.closeLogin()
    }

    /**
     * 表单登录提交了：表单登录没有会话，也就没有"确认了"那一步，提交就当作确认。
     * 返回这一轮的号，提交失败时原样交给 [formSubmitFailed]。
     */
    fun formSubmitted(providerId: String): Int {
        val chosen = state.chosen
        if (open && chosen?.providerId == providerId && chosen.lead == RowLead.SIGN_IN) confirmedSeen = true
        return turn
    }

    /** 提交失败、而且还是这一轮：确认作废（答的是别的轮次就什么都不做）。 */
    fun formSubmitFailed(askedTurn: Int) {
        if (askedTurn == turn) confirmedSeen = false
    }

    /** 登录会话变了：选中的这一行的登录确认了，记下来。 */
    fun loginChanged() {
        val login = state.chosen?.let { loginFor(it.providerId) }
        if (open && login?.phase == LoginPhase.CONFIRMED) confirmedSeen = true
    }

    /**
     * 平台那一列变了。选中的这一行在登录途中变成了已登录、而它的登录并没有确认过：
     * 那是更早的一次登录（关窗之前确认的）晚到的账号。这一行已经登录了：这一次登录停下，
     * 这一行改成账号那一幅。不放动画，也不关窗。
     */
    fun rowsChanged() {
        val chosen = state.chosen
        if (!open || chosen == null || chosen.lead != RowLead.SIGN_IN || state.done || confirmedSeen) return
        val summary = ports.rows().firstOrNull { it.providerId == chosen.providerId }
        if (summary == null || rowStatus(summary) != RowStatus.SIGNED_IN) return
        val login = loginFor(chosen.providerId)
        if (login?.phase == LoginPhase.CONFIRMED) return
        turn += 1
        ports.closeLogin()
        set(LoginWindowState(chosen = LoginChosen(chosen.providerId, RowLead.ACCOUNT), done = false))
    }

    /**
     * 一次登录的结局（每一声只报一次）。是选中的这一行这一轮的登录、账号读到了：
     * 放登录成功的动画（窗口留到动画让它走），动效关着就当场关窗。
     */
    fun completed(providerId: String, accountRead: Boolean) {
        val chosen = state.chosen
        if (!open || state.done || chosen == null || chosen.lead != RowLead.SIGN_IN || chosen.providerId != providerId) return
        if (!accountRead) return
        if (ports.playsDone()) set(state.copy(done = true)) else ports.closeWindow()
    }

    /** 动画放完了，或者被跳过了：它不再画。窗口由调用的人关。 */
    fun doneEnded() {
        if (state.done) set(state.copy(done = false))
    }

    /** 动效的开关变了。动画放着的时候被关掉：当场结束，窗口照常关。 */
    fun motionChanged() {
        if (!state.done || ports.playsDone()) return
        set(state.copy(done = false))
        ports.closeWindow()
    }

    /** 窗口此刻是不是开着（测试与调试用；业务判断都以 [state] 为准）。 */
    fun isOpen(): Boolean = open
}

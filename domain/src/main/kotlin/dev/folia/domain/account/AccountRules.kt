package dev.folia.domain.account

/**
 * 在线账户的平台行规则。
 *
 * 逐条对齐 sonnet `components/login/platformRows.ts` 与 `library/core/account/accountRules.ts`：
 * 一行此刻是什么状态、那一列怎么排、选中之后通向哪一幅、能不能登出、这一轮登录算不算"还在走"。
 * 全是纯函数——主页的登录按钮、登录窗口的左列、面板的账户页签读的是同一套判断。
 */

/** 一行（一个平台）此刻的状态（`platformRows.ts:14-22`）。 */
enum class RowStatus {
    /** 账号在。 */
    SIGNED_IN,

    /** 登录失效：平台回了 `auth-required`，账号已经不算数了。 */
    RAN_OUT,

    /** 要登录，但还没有人登录。 */
    SIGNED_OUT,

    /** 免登录平台（游客可用）：不画登录入口，直接显示它自己的能力。 */
    ACCOUNTLESS,

    /**
     * 不能选、也不能开始一次新登录：运行环境够不着它（`configured` 为假），
     * 或者路还没走全（`canSignIn` 为假）。两种都不能点，但只有前一种会清掉已登录的账号。
     */
    OFF,

    /** 账号还在问（会话没水合完），先别急着画成"没登录"。 */
    CHECKING,
}

/** 选中一行之后右边是什么（`window/loginView.ts:30-35`）。OFF 返回 null：不能选。 */
enum class RowLead { ACCOUNT, ACCOUNTLESS, SIGN_IN }

/** 账户真源给的状态（`types/onlineMusic.ts` 的 `ProviderAccountSummary.status`）。 */
enum class AccountStatus { UNKNOWN, AUTHENTICATED, ANONYMOUS }

/** 会话水合（`hydration`）：启动时先把存着的账号显示出来，再问平台。 */
enum class Hydration { READY, LOADING }

/** 登录会话的阶段（`account.contract.ts:39-47` `LibraryLoginPhase`）。 */
enum class LoginPhase {
    /** 正在等平台说它有哪几种登录方式。 */
    RESOLVING_METHODS,

    /** 平台声明了多种方式、还没选，不向平台要码（两步式的第一步）。 */
    CHOOSING_METHOD,

    /** 密码登录：等用户填表；提交中也是它，由表单自己显示转圈。 */
    PASSWORD,

    /** 在浏览器里确认的登录，等用的人按"打开浏览器"。 */
    READY,

    /** 正在要二维码或开始浏览器登录。 */
    LOADING,

    /** 平台报的状态：等扫码 / 已扫 / 已确认 / 过期 / 出错。 */
    WAITING,
    SCANNED,
    CONFIRMED,
    EXPIRED,
    ERROR,

    /** 账号读到了，正在做平台声明的登录后检查。 */
    CHECKING,
}

/** 密码登录提交失败的原因（`account.contract.ts:49-63`）：界面按它给一句能照做的提示。 */
enum class PasswordLoginError {
    /** 账号或密码不对：让用户重填，不要当成登录态过期。 */
    INVALID_CREDENTIALS,

    /** 连不上服务器（地址写错、NAS 没开、网络不通）。 */
    NETWORK,

    /** 服务器回了，但不是能登录的状态（没这项能力、地址不对）。 */
    UNAVAILABLE,

    /** 前面那一层（FN Connect 网关）要求先在网页里登录一次。 */
    WEB_LOGIN_REQUIRED,

    /** 登录成功了，可账户刷新没跟上。 */
    REFRESH,

    UNKNOWN,
}

/** 平台声明的登录方式（`account.contract.ts:174-187`）。 */
enum class LoginMethodKind { QR_CODE, BROWSER, PASSWORD }

data class LoginMethod(
    val id: String,
    val kind: LoginMethodKind,
    val label: String,
)

data class AccountUser(
    val id: String,
    val nickname: String,
    val avatarUrl: String? = null,
    /** 会员类型：0/空 = 不是会员（面板上挂的那顶小皇冠）。 */
    val vipType: Int = 0,
    /** 会员档位的显示名：「黑胶VIP」「超级VIP」；不是会员时为空。 */
    val vipLabel: String? = null,
    /** 会员到期时间（epoch 毫秒），界面按日期显示；接口没给就为空。 */
    val vipExpireAt: Long? = null,
)

/** 一个平台此刻能不能被这个运行环境用（`ProviderAccountSummary.availability`）。 */
data class Availability(
    val configured: Boolean = true,
    val canSignIn: Boolean = true,
)

/**
 * 平台作为一行时的全部事实（`types/onlineMusic.ts` `ProviderAccountSummary` 的领域投影）。
 *
 * 只留 UI 定状态与排序要用的字段：具体平台的凭证、刷新令牌这些留在 data 层，不进 domain。
 */
data class ProviderAccount(
    val providerId: String,
    val displayName: String,
    val shortName: String = displayName,
    /** 需不需要账号：false = 游客可用，行状态为 [RowStatus.ACCOUNTLESS]。 */
    val requiresAccount: Boolean = true,
    val availability: Availability = Availability(),
    val status: AccountStatus = AccountStatus.UNKNOWN,
    val hydration: Hydration = Hydration.READY,
    /** 平台给的错误码原文；`auth-required` 是"登录失效"。 */
    val error: String? = null,
    val user: AccountUser? = null,
    /** 这个平台有没有"同步数据"这种东西。 */
    val canSync: Boolean = false,
    /** 平台声明的登录方式；空 = 单步流程（选中即开始扫码）。 */
    val methods: List<LoginMethod> = emptyList(),
)

/** 一行此刻是什么状态（`platformRows.ts:20-26`）。 */
fun rowStatus(provider: ProviderAccount): RowStatus {
    if (!provider.availability.configured || !provider.availability.canSignIn) return RowStatus.OFF
    if (!provider.requiresAccount) return RowStatus.ACCOUNTLESS
    if (provider.status == AccountStatus.AUTHENTICATED) return RowStatus.SIGNED_IN
    if (provider.status == AccountStatus.UNKNOWN || provider.hydration == Hydration.LOADING) return RowStatus.CHECKING
    return if (provider.error == AUTH_REQUIRED) RowStatus.RAN_OUT else RowStatus.SIGNED_OUT
}

/** `auth-required` 是原文串，不换成 enum：错误码要原样透传（契约 01 §5）。 */
const val AUTH_REQUIRED: String = "auth-required"

private fun rank(status: RowStatus): Int = when (status) {
    RowStatus.SIGNED_IN -> 1
    RowStatus.RAN_OUT -> 2
    // 其余并列：保持注册序（sort 是稳定的，Kotlin 的 sortedBy 也是稳定排序）。
    RowStatus.SIGNED_OUT, RowStatus.ACCOUNTLESS, RowStatus.OFF, RowStatus.CHECKING -> 3
}

/**
 * 那一列的顺序（`platformRows.ts:33-38`）：正在用的平台最前，然后是已登录的、登录失效的，
 * 其余按注册的顺序。够不着的平台照样列出来，只是置灰、不能选。
 */
fun orderRows(providers: List<ProviderAccount>, firstId: String?): List<ProviderAccount> =
    providers
        .withIndex()
        .sortedWith(
            compareBy(
                { if (it.value.providerId == firstId) 0 else rank(rowStatus(it.value)) },
                { it.index },
            ),
        )
        .map { it.value }

/** 选中一行之后通向哪一幅；OFF 行不能选（`loginView.ts:32-35`）。 */
fun rowLeadsTo(status: RowStatus): RowLead? = when (status) {
    RowStatus.OFF -> null
    RowStatus.SIGNED_IN -> RowLead.ACCOUNT
    RowStatus.ACCOUNTLESS -> RowLead.ACCOUNTLESS
    else -> RowLead.SIGN_IN
}

/** 能不能登出（`accountRules.ts:88`）：只有"已登录且显示着账号"的行可以。 */
fun canLogoutProvider(provider: ProviderAccount?): Boolean =
    provider != null && rowStatus(provider) == RowStatus.SIGNED_IN && provider.user != null

/** 这一轮登录算不算还在走（`accountRules.ts:121-124`）：这几种阶段关窗要停掉它。 */
fun isLoginUnderWay(phase: LoginPhase): Boolean = when (phase) {
    LoginPhase.RESOLVING_METHODS,
    LoginPhase.LOADING,
    LoginPhase.WAITING,
    LoginPhase.SCANNED,
    LoginPhase.CONFIRMED,
    LoginPhase.CHECKING,
    -> true

    LoginPhase.CHOOSING_METHOD,
    LoginPhase.PASSWORD,
    LoginPhase.READY,
    LoginPhase.EXPIRED,
    LoginPhase.ERROR,
    -> false
}

/** 窗口右边此刻的样子（`loginView.ts:37-57` `LoginScene`）。 */
enum class LoginScene {
    /** 还没有选平台。 */
    NONE,
    ACCOUNT,
    ACCOUNTLESS,

    /** 等用的人选登录方式。 */
    METHODS,

    /** 账号密码类平台：表单式登录。 */
    FORM,

    /** 浏览器登录，等用的人点按钮。 */
    BROWSER_READY,

    /** 正在取二维码，或者正在打开浏览器。 */
    PREPARING,

    /** 二维码等着扫。 */
    CODE,

    /** 等浏览器里确认。 */
    BROWSER,
    SCANNED,

    /** 确认了，正在读账号。 */
    READING,

    /** 账号读到了，正在做平台的登录后检查。 */
    CHECKING,

    /** 平台的配置清单。 */
    SETUP,

    /** 登录交出了一种失败。 */
    FAILED,
}

/**
 * 选中的这一行右边该画什么（`loginView.ts:74-95`）。
 *
 * [hasLoginForm] 由平台声明决定（Navidrome 有表单）；[@param setupOpen] 是配置清单开着（本轮还没有清单，恒 false）。
 */
fun loginScene(
    lead: RowLead?,
    phase: LoginPhase?,
    inBrowser: Boolean,
    failed: Boolean,
    hasLoginForm: Boolean,
    setupOpen: Boolean = false,
): LoginScene {
    if (lead == null) return LoginScene.NONE
    if (setupOpen) return LoginScene.SETUP
    if (lead == RowLead.ACCOUNT) return LoginScene.ACCOUNT
    if (lead == RowLead.ACCOUNTLESS) return LoginScene.ACCOUNTLESS
    if (failed) return LoginScene.FAILED
    if (hasLoginForm) return LoginScene.FORM
    return when (phase) {
        LoginPhase.CHOOSING_METHOD -> LoginScene.METHODS
        LoginPhase.READY -> LoginScene.BROWSER_READY
        LoginPhase.WAITING -> if (inBrowser) LoginScene.BROWSER else LoginScene.CODE
        LoginPhase.SCANNED -> LoginScene.SCANNED
        LoginPhase.CONFIRMED -> LoginScene.READING
        LoginPhase.CHECKING -> LoginScene.CHECKING
        else -> LoginScene.PREPARING
    }
}

/**
 * 密码登录失败判别（`account.contract.ts:49-63`）。
 *
 * 输入是数据层能如实拿到的三件事：HTTP 状态、Subsonic 响应体里的错误码、以及这次请求有没有连上。
 * 不把"登录失败"揉成一句话——网络、地址、账号密码、网关拦截是四种要用户做不同事情的故障。
 */
fun passwordErrorOf(
    httpStatus: Int?,
    subsonicCode: Int?,
    reachedServer: Boolean,
): PasswordLoginError {
    if (!reachedServer) return PasswordLoginError.NETWORK
    // Subsonic 的错误码是有语义的：40 = 账号或密码不对，30 = 版本不兼容，10 = 缺参数，0 = 正常。
    if (subsonicCode == 40) return PasswordLoginError.INVALID_CREDENTIALS
    // 网关那一层拦下来时通常回 401/403 且不是 Subsonic 的 JSON：先按"要先网页登录"报，
    // 只有当服务器确实回了 Subsonic 的 40 时才算密码错（上面那条）。
    if (httpStatus == 401 || httpStatus == 403) return PasswordLoginError.WEB_LOGIN_REQUIRED
    if (httpStatus == 404 || httpStatus == 502 || httpStatus == 503) return PasswordLoginError.UNAVAILABLE
    if (httpStatus != null && httpStatus >= 500) return PasswordLoginError.UNAVAILABLE
    if (httpStatus != null && httpStatus in 200..299) return PasswordLoginError.INVALID_CREDENTIALS
    return PasswordLoginError.UNKNOWN
}

package dev.folia.data.online.lx

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「装没装音源」这条判定直接决定洛雪在界面上出不出现（歌单墙 / 推荐页 / 搜索来源 / 账户行）。
 *
 * 最容易出错的一格是「导入过但关掉了」：它不是可用音源，洛雪那时取不到地址，
 * 摆出来只会让人以为坏了。
 */
class LxSourceVisibilityTest {

    private fun source(id: String, enabled: Boolean) = LxSource(
        id = id,
        name = "音源 $id",
        script = "/* stub */",
        enabled = enabled,
    )

    @Test
    fun `一份也没导入时洛雪不出现`() {
        assertFalse(LxSourceManager.anyEnabled(emptyList()))
    }

    @Test
    fun `导入并启用后出现`() {
        assertTrue(LxSourceManager.anyEnabled(listOf(source("a", enabled = true))))
    }

    @Test
    fun `只导入但全部关掉时仍然不出现`() {
        assertFalse(LxSourceManager.anyEnabled(listOf(source("a", false), source("b", false))))
    }

    @Test
    fun `有一份启用就够`() {
        assertTrue(LxSourceManager.anyEnabled(listOf(source("a", false), source("b", true))))
    }
}

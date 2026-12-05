package dev.folia.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCompareTest {

    @Test
    fun `点分数字按段比较而不是按字符串`() {
        // 字符串比较会认为 "0.1.9" > "0.1.10"，这正是要防的坑。
        assertTrue(VersionCompare.isNewer("0.1.10", "0.1.9"))
        assertTrue(VersionCompare.isNewer("0.2.0", "0.1.99"))
        assertTrue(VersionCompare.isNewer("1.0", "0.9.9"))
    }

    @Test
    fun `v 前缀与缺失段按零补齐`() {
        assertEquals(0, VersionCompare.compare("v0.1.10", "0.1.10"))
        assertEquals(0, VersionCompare.compare("0.2", "0.2.0"))
        assertTrue(VersionCompare.isNewer("v0.2", "0.1.10"))
    }

    @Test
    fun `相同版本不算新`() {
        assertFalse(VersionCompare.isNewer("0.1.10", "0.1.10"))
        assertFalse(VersionCompare.isNewer("0.1.10", "0.1.11"))
    }

    @Test
    fun `预发布后缀与构建元数据被忽略`() {
        assertEquals(0, VersionCompare.compare("0.2.0-beta.1", "0.2.0"))
        assertTrue(VersionCompare.isNewer("0.2.0-beta.1", "0.1.10"))
        assertEquals(0, VersionCompare.compare("0.1.10+dev", "0.1.10"))
    }

    @Test
    fun `不规范版本号不抛异常`() {
        assertEquals(0, VersionCompare.compare("nightly", "0"))
        assertFalse(VersionCompare.isNewer("", "0.1.10"))
    }
}

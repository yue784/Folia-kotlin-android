package dev.folia.data.lyrics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯音乐提示判定（`LyricTextRules`，上游 `utils/lyrics/pureMusic.ts`）。 */
class LyricTextRulesTest {

    @Test
    fun `纯音乐提示与署名共存时判定为纯音乐`() {
        assertTrue(
            LyricTextRules.isPureMusicLyricText(
                "作词 : 某人\n此曲为纯音乐，请您欣赏\n编曲 : 某人",
            ),
        )
    }

    @Test
    fun `正文出现纯音乐三字不算纯音乐`() {
        assertFalse(
            LyricTextRules.isPureMusicLyricText(
                "这首歌的纯音乐部分很好听\n我们继续唱下去",
            ),
        )
        assertFalse(LyricTextRules.isPureMusicLyricText(""))
    }

    @Test
    fun `夹在提示里的 JSON 行会被忽略`() {
        // 覆盖 JSON_LINE_PATTERN：Android(ICU) 下花括号必须成对转义，否则整类初始化直接崩。
        assertTrue(
            LyricTextRules.isPureMusicLyricText(
                "此曲为纯音乐，请欣赏\n{\"language\":\"zh\"}",
            ),
        )
    }

    @Test
    fun `KRC 逐字标签不会被当成正文`() {
        assertTrue(
            LyricTextRules.isPureMusicLyricText(
                "[0,1000]<0,500,0>此曲<500,500,0>纯音乐，请您欣赏",
            ),
        )
    }
}

package dev.folia.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 飞牛地址的归一。
 *
 * 这一层错一个字符，用户看到的就是「登录失败 / 不是 JSON / 连不上」——
 * 三种错法在界面上长得差不多，所以规则本身要能被单独钉住。
 */
class FeiniuUrlsTest {

    @Test
    fun `不带点的短码按 FN ID 拼中继域名`() {
        assertEquals("https://baixiao.fnos.net", FeiniuUrls.fromLoginInput("baixiao"))
        assertEquals("https://baixiao.fnos.net", FeiniuUrls.fromLoginInput("  BaiXiao "))
        // 带了端口：中继也照抄（有些人把反代挂在别的端口上）。
        assertEquals("https://baixiao.fnos.net:8443", FeiniuUrls.fromLoginInput("baixiao:8443"))
    }

    @Test
    fun `写了 IP 或域名就照原样，不改成 https`() {
        // 局域网那台几乎都是 http：默认给它 https 会去连 443，那里没有服务。
        assertEquals("192.168.1.10:5666", FeiniuUrls.fromLoginInput("192.168.1.10:5666"))
        assertEquals("nas.lan", FeiniuUrls.fromLoginInput("nas.lan"))
        assertEquals("http://nas.lan:5666", FeiniuUrls.fromLoginInput("http://nas.lan:5666"))
    }

    @Test
    fun `浏览器地址栏那一整条也能用`() {
        // 飞牛音乐的网页地址是 …/music/，接口在它下面的 /music/api/v1。
        assertEquals("http://192.168.1.10:5666", FeiniuUrls.normalize("http://192.168.1.10:5666/music/"))
        assertEquals("http://192.168.1.10:5666", FeiniuUrls.normalize("http://192.168.1.10:5666/music/api/v1/"))
        // 中文冒号与空格是手机上最常见的两种手滑。
        assertEquals("192.168.1.10:5666", FeiniuUrls.normalize(" 192.168.1.10：5666 "))
    }

    @Test
    fun `http 地址不带端口时补 5666，https 不补`() {
        assertEquals("http://192.168.1.10:5666", FeiniuUrls.withSchemeAndPort("192.168.1.10"))
        assertEquals("http://192.168.1.10:8080", FeiniuUrls.withSchemeAndPort("192.168.1.10:8080"))
        assertEquals("https://abcd.fnos.net", FeiniuUrls.withSchemeAndPort("https://abcd.fnos.net"))
    }

    @Test
    fun `中继地址要带 mode=relay，局域网不用`() {
        assertTrue(FeiniuUrls.isRelay("https://abcd.fnos.net"))
        assertFalse(FeiniuUrls.isRelay("192.168.1.10:5666"))

        val relay = FeiniuUrls.authHeaders("https://abcd.fnos.net", "tk")
        assertEquals("music-token=tk; mode=relay", relay["Cookie"])

        val local = FeiniuUrls.authHeaders("192.168.1.10:5666", "tk")
        assertEquals("music-token=tk", local["Cookie"])
    }

    @Test
    fun `接口与串流地址都挂在 music api v1 下面`() {
        assertEquals("http://nas:5666/music/api/v1", FeiniuUrls.apiBase("http://nas:5666"))
        assertEquals(
            "http://nas:5666/music/api/v1/track/stream?guid=a%20b",
            FeiniuUrls.streamUrl("http://nas:5666", "a b"),
        )
        assertEquals(
            "http://nas:5666/music/api/v1/static/cover?coverId=c1&size=480",
            FeiniuUrls.coverUrl("http://nas:5666", "c1"),
        )
        // 没封面就别拼一个必然 404 的地址出来。
        assertEquals(null, FeiniuUrls.coverUrl("http://nas:5666", ""))
    }

    @Test
    fun `预填：中继地址还给用户一个短码`() {
        assertEquals("baixiao", FeiniuUrls.fnIdOf("https://baixiao.fnos.net"))
        assertEquals("", FeiniuUrls.fnIdOf("192.168.1.10:5666"))
    }

    @Test
    fun `洛雪的酷我 id 前缀要认`() {
        assertEquals("228908", LxMusicApi.nativeId("kw:228908"))
        assertEquals(null, LxMusicApi.nativeId("228908"))
        assertEquals(null, LxMusicApi.nativeId("wy:1"))
    }
}

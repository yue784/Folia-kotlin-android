package dev.folia.data.online

import java.math.BigInteger
import java.nio.charset.StandardCharsets

/**
 * 酷狗 Android 版签名与裸 RSA。
 *
 * 单独抽出来是因为这两处最容易「看起来对但服务端不认」：
 *  - 裸 RSA 要求明文**左补零**到 128 字节再 `m^e mod n`，输出定长大写 hex；
 *  - 签名要**拼正文**，且所有参数（含设备参数）按 key 排序后取值原串。
 *
 * 抽成纯函数后可以脱离 Android 直接对拍，改算法时能立刻验证。
 */
internal object KugouSign {

    /** Android 版签名盐（`helper.js` 的 `signatureAndroidParams`）。 */
    const val ACCOUNT_SALT = "OIlwieks28dk2k092lksi2UIkp"

    /**
     * 取流网关（`gateway.kugou.com`）用的盐。
     *
     * 和账号接口不是同一套：`/v5/url` 走的是 tracker 线路，`kugou.js` 里
     * `KG_ANDROID_SIGN_SALT` 专门给了这个值。用错盐服务端只回 `status=2`（转二次验证），
     * 拿不到任何错误说明——所以两套盐必须分开。
     */
    const val TRACKER_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"

    /** 酷狗内置 1024 位公钥模数（`crypto.js` 的 `publicRasKey`，指数固定 65537）。 */
    private const val MODULUS_HEX =
        "c8006ed03842d2628209bd314984ca5ed6cfe06e30c95f9d4704d9c49791d7a935ba950ecb0bc8ebf5" +
            "f5994f0bac927a7eb151b3c1de343303fa539c83136eccfd7d7e511e2dbce18eaa9f784c9b50d443e7" +
            "5865979e0a5e216e46c684066a8d6b998580bbaa22d73f5790286bb14742e83244e44db6d707ffe162" +
            "c5c7002d45"

    private const val KEY_BYTES = 128

    /** 裸 RSA：明文左补零到密钥长度，`m^e mod n`，输出定长大写 hex。 */
    fun rawRsaHex(plain: String): String = rawRsa(plain, MODULUS_HEX)

    /**
     * 登录换证（`/v5/login_by_token`）用的裸 RSA。
     *
     * 它和 [rawRsaHex] 算法完全一样，只是**模数不同**：登录网关那一侧用的是另一把
     * 1024 位公钥（`kugou.js:193` `KG_RSA_MODULUS`）。用错模数解出来是乱码，
     * 服务端只回 `status=0`，看不出是哪一步的问题。
     */
    fun loginRsaHex(plain: String): String = rawRsa(plain, LOGIN_MODULUS_HEX)

    private fun rawRsa(plain: String, modulusHex: String): String {
        val raw = plain.toByteArray(StandardCharsets.UTF_8)
        if (raw.size > KEY_BYTES) return ""
        val padded = ByteArray(KEY_BYTES)
        raw.copyInto(padded, 0)
        val message = BigInteger(1, padded)
        val encrypted = message.modPow(BigInteger.valueOf(65537L), BigInteger(modulusHex, 16))
        return encrypted.toString(16).padStart(KEY_BYTES * 2, '0').uppercase()
    }

    /** 登录网关的 1024 位模数（`kugou.js:193` `KG_RSA_MODULUS`）。 */
    private const val LOGIN_MODULUS_HEX =
        "c40a2d0da76511f3bb1cc2bbd3afbd8bea83b4d6b05b6c13eb8920c53f1af7679b32ba0d0edb843240e" +
            "f1b836efed3ee240734c14c1399fd6594d16af22f52525d14d72e0155c6dcc8638d4f7bb94f3a0b1f" +
            "4c29f991972f2a160a25eb0a9e724336be7f69bbd319ffab1c6dd8470b021dc434f3faba89f4a2a01" +
            "b33bdbdd08b"

    /**
     * 标准 RSAES-PKCS#1 v1.5 加密，输出**大写** hex。
     *
     * 设备注册（`/risk/v2/r_register_dev`）的 `p` 参数用的是这一套，和取流/登录的
     * 裸 RSA 不是一个东西：裸 RSA 没有随机填充，同样的明文每次结果相同；PKCS#1 每次
     * 都不同，服务端要能解出 `{"aes":…,"uid":…,"token":…}`。
     */
    fun rsaPkcs1Hex(plain: String): String = try {
        val der = java.util.Base64.getDecoder().decode(STANDARD_SPKI_BASE64)
        val key = java.security.KeyFactory.getInstance("RSA")
            .generatePublic(java.security.spec.X509EncodedKeySpec(der))
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
            .uppercase()
    } catch (error: Exception) {
        ""
    }

    /** 标准版公钥（SPKI DER 的 base64，去掉 PEM 头尾）。 */
    private const val STANDARD_SPKI_BASE64 =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDIAG7QOELSYoIJvTFJhMpe1s/gbjDJX51HBNnEl5HXqTW6" +
            "lQ7LC8jr9fWZTwusknp+sVGzwd40MwP6U5yDE27M/X1+UR4tvOGOqp94TJtQ1EPnWGWXngpeIW5GxoQGao1" +
            "rmYWAu6oi1z9XkChrsUdC6DJE5E221wf/4WLFxwAtRQIDAQAB"

    /** Android 版签名：`md5(盐 + 排序后的 key=value + 正文 + 盐)`。 */
    fun androidSignature(
        params: Map<String, String>,
        body: String = "",
        salt: String = ACCOUNT_SALT,
    ): String =
        md5Hex(
            salt +
                params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } +
                body +
                salt,
        )

    /** 取流网关签名（`signatureKGAndroidParams`），与账号接口只差一个盐。 */
    fun trackerSignature(params: Map<String, String>): String =
        androidSignature(params, "", TRACKER_SALT)

    /**
     * 取流参数里的 `key`：`md5(hash + secret + appid + mid + userid)`。
     *
     * 它和 `signature` 是两道独立的校验：签名证明请求是客户端发的，`key` 证明
     * 「这个 hash 该给谁」。缺了它网关照回 `status=2`，看起来像账号没权限。
     */
    fun trackerKey(hash: String, appId: String, mid: String, userId: String): String =
        md5Hex(
            hash.trim().lowercase() +
                TRACKER_SECRET +
                appId +
                mid +
                userId.filter { it.isDigit() }.ifEmpty { "0" },
        )

    private const val TRACKER_SECRET = "185672dd44712f60bb1736df5a377e82"
}

package dev.folia.data.online.lx

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 洛雪自定义音源的运行环境。
 *
 * 用 WebView 当 JS 引擎，而不是引入 QuickJS/Rhino：
 *  - 社区音源大量用 async/await、可选链、`TextDecoder`，WebView 的 V8 全都原生支持；
 *  - 不用加一份几 MB 的 native 依赖，也不用为 ABI 打包发愁。
 *
 * 代价是 WebView 只能在主线程用，所以：
 *  - **脚本执行**经 `evaluateJavascript` 在主线程发起（一次性，几百毫秒）；
 *  - **网络请求**走 `@JavascriptInterface` 回调到 IO 线程，完成后把结果 `evaluateJavascript` 回 JS。
 *    绝不能在 bridge 里同步等 HTTP：JS 跑在主线程，同步等待就是一次 ANR。
 *
 * 安全边界：脚本能拿到的东西只有这个 bridge 暴露的几项（HTTP / 摘要 / 加解密 / 压缩），
 * 没有文件、没有 Context、没有应用数据。即便如此，它仍是用户主动导入的代码，
 * 与在洛雪客户端里导入同源——设置页的说明里写明了这一点。
 */
class LxScriptRuntime(context: Context) {

    data class Loaded(val platforms: List<String>)

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Dispatchers.Main.immediate
    private val lock = Mutex()

    private var webView: WebView? = null
    private var loadedId: String? = null
    private var loadedPlatforms: List<String> = emptyList()

    private var initSignal: CompletableDeferred<Loaded>? = null
    private var lastScriptError: String? = null

    private val pending = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val nextCallId = AtomicInteger(1)

    /**
     * 加载一份脚本，等它 `send('inited')`。
     *
     * 同一份脚本只加载一次（取地址是逐首调用的，每次都重跑脚本会明显变慢）。
     */
    suspend fun load(source: LxSource): Loaded = lock.withLock {
        if (loadedId == source.id && webView != null) return@withLock Loaded(loadedPlatforms)

        val view = freshPage()
        loadedId = null
        lastScriptError = null
        val signal = CompletableDeferred<Loaded>()
        initSignal = signal

        evaluate(view, source.script)
        // 很多音源是异步初始化的：先探几个接口、几百毫秒后才 send('inited')，所以必须等。
        val loaded = withTimeoutOrNull(INIT_TIMEOUT_MS) { signal.await() }
            ?: throw LxSourceException(
                lastScriptError?.let { "音源没有初始化成功：$it" }
                    ?: "音源没有响应：15 秒内没有 send('inited')，可能不是洛雪音源，或它依赖的接口不可达。",
            )
        loadedId = source.id
        loadedPlatforms = loaded.platforms
        loaded
    }

    /**
     * 向脚本要一首歌的播放地址。
     *
     * [platform] 是洛雪的平台键（kw / kg / tx / wy / mg）；[mediaId] 是平台原生 id。
     * 返回值只接受 http(s) 地址——脚本偶尔会回 `{url: ...}` 或 `{status, data}`，两种都认。
     */
    suspend fun musicUrl(
        source: LxSource,
        platform: String,
        mediaId: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        quality: String,
    ): String {
        val loaded = load(source)
        if (platform !in loaded.platforms) {
            throw LxSourceException("这个音源不支持 $platform")
        }
        val musicInfo = JSONObject()
            .put("songmid", mediaId)
            .put("musicId", mediaId)
            .put("songId", mediaId)
            .put("hash", mediaId)
            .put("id", mediaId)
            .put("name", title)
            .put("singer", artist)
            .put("albumName", album)
            .put("interval", (durationMs / 1000L).toInt())
        val payload = JSONObject()
            .put("source", platform)
            .put("action", "musicUrl")
            .put("info", JSONObject().put("type", lxQuality(quality)).put("musicInfo", musicInfo))
        val result = invoke(payload)
        if (!result.optBoolean("ok", false)) {
            throw LxSourceException(result.optString("error").ifBlank { "音源没有给出地址" })
        }
        val data = result.opt("data")
        val url = when (data) {
            is String -> data
            is JSONObject -> data.optString("url").ifBlank { data.optString("data") }
            else -> ""
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw LxSourceException("音源没有给出版权可播的地址")
        }
        return url
    }

    /** 资源用完就关，进程退出 / 用户关闭所有音源时调用。 */
    fun close() {
        scope.launch {
            withContext(main) {
                webView?.destroy()
                webView = null
            }
            loadedId = null
        }
    }

    // ------------------------------------------------------------------
    // 页面与调用
    // ------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun freshPage(): WebView = withContext(main) {
        val view = webView ?: try {
            WebView(appContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkImage = true
                addJavascriptInterface(Bridge(), BRIDGE_NAME)
                webView = this
            }
        } catch (error: Throwable) {
            // 少数精简系统把 WebView 摘掉了：这时给一句人话，别让调用方收到 NoClassDefFoundError。
            throw LxSourceException("这台设备的 WebView 不可用，无法运行自定义音源。")
        }
        val ready = CompletableDeferred<Unit>()
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                ready.complete(Unit)
            }
        }
        view.loadDataWithBaseURL(BASE_URL, BOOTSTRAP_HTML, "text/html", "utf-8", null)
        withTimeoutOrNull(PAGE_TIMEOUT_MS) { ready.await() }
            ?: throw LxSourceException("音源运行环境加载失败（页面 10 秒没有就绪）")
        view
    }

    private suspend fun evaluate(view: WebView, script: String) = withContext(main) {
        view.evaluateJavascript(script, null)
    }

    private suspend fun invoke(payload: JSONObject): JSONObject {
        val view = webView ?: throw LxSourceException("音源运行环境还没准备好")
        val id = nextCallId.getAndIncrement()
        val signal = CompletableDeferred<String>()
        pending[id] = signal
        return try {
            evaluate(view, "__lx_invoke($id, ${JSONObject.quote(payload.toString())})")
            val text = withTimeoutOrNull(INVOKE_TIMEOUT_MS) { signal.await() }
                ?: throw LxSourceException("音源取地址超时（${INVOKE_TIMEOUT_MS / 1000} 秒）")
            JSONObject(text)
        } finally {
            pending.remove(id)
        }
    }

    private fun postJs(js: String) {
        scope.launch {
            runCatching { withContext(main) { webView?.evaluateJavascript(js, null) } }
        }
    }

    private inner class Bridge {

        /** `send('inited', {sources})`：声明这个音源支持哪些平台。 */
        @JavascriptInterface
        fun inited(json: String) {
            val platforms = runCatching {
                val data = JSONObject(json)
                val sources = data.optJSONObject("sources") ?: data
                sources.keys().asSequence().toList()
            }.getOrDefault(emptyList())
            initSignal?.complete(Loaded(platforms))
        }

        /** 脚本里的未捕获异常：先记下来，初始化超时时把它带给用户。 */
        @JavascriptInterface
        fun failed(message: String) {
            lastScriptError = message.take(300)
        }

        @JavascriptInterface
        fun http(id: Int, url: String, optionsJson: String) {
            scope.launch {
                val payload = runCatching { LxHttp.execute(url, optionsJson) }
                    .getOrElse { JSONObject().put("error", it.message ?: "网络错误").toString() }
                postJs("__lx_http_done($id, ${JSONObject.quote(payload)})")
            }
        }

        @JavascriptInterface
        fun invokeDone(id: Int, json: String) {
            pending[id]?.complete(json)
        }

        @JavascriptInterface
        fun log(message: String) {
            // 音源作者的调试输出：留一行在 logcat，设置页不显示（否则一屏都是噪音）。
            android.util.Log.d("LxSource", message.take(400))
        }

        @JavascriptInterface
        fun md5(text: String): String = LxCrypto.md5(text)

        @JavascriptInterface
        fun randomBytes(size: Int): String = LxCrypto.randomBytes(size)

        @JavascriptInterface
        fun aes(data: String, key: String, iv: String, mode: String, decrypt: Boolean): String =
            LxCrypto.aes(data, key, iv, mode, decrypt)

        @JavascriptInterface
        fun rsa(data: String, key: String): String = LxCrypto.rsa(data, key)

        @JavascriptInterface
        fun zlib(data: String, inflate: Boolean): String = LxCrypto.zlib(data, inflate)
    }

    private companion object {
        const val BRIDGE_NAME = "LXNative"
        const val BASE_URL = "https://lx.local/"
        const val PAGE_TIMEOUT_MS = 10_000L
        const val INIT_TIMEOUT_MS = 15_000L
        const val INVOKE_TIMEOUT_MS = 20_000L

        /** 洛雪的档位写法：脚本按这个字符串挑地址。 */
        fun lxQuality(quality: String): String = when {
            quality.contains("flac", ignoreCase = true) || quality.contains("lossless", ignoreCase = true) -> "flac"
            quality.contains("128") -> "128k"
            else -> "320k"
        }

        /**
         * 复刻洛雪桌面端暴露给脚本的那套全局 API。
         *
         * 注意：这里刻意不用 ES 模板字符串（`${...}`），因为整段 JS 是 Kotlin 的 raw string，
         * 模板字符串的 `${}` 会被 Kotlin 当成自己的插值。用字符串拼接，省掉一层转义。
         */
        val BOOTSTRAP_HTML: String = """
<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"></head>
<body><script>
(function () {
  var HANDLERS = {};
  var REQ = {};
  var REQ_SEQ = 0;

  function toBytes(value) {
    if (value == null) return new Uint8Array(0);
    if (value instanceof Uint8Array) return new Uint8Array(value);
    if (value instanceof ArrayBuffer) return new Uint8Array(value);
    if (Array.isArray(value)) return new Uint8Array(value);
    if (typeof value === 'string') return new TextEncoder().encode(value);
    return new TextEncoder().encode(String(value));
  }

  function fromB64(b64) {
    var bin = atob(b64 || '');
    var out = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return new LxBuffer(out);
  }

  function toB64(value) {
    var buf = toBytes(value);
    var s = '';
    for (var i = 0; i < buf.length; i += 0x8000) {
      s += String.fromCharCode.apply(null, buf.subarray(i, i + 0x8000));
    }
    return btoa(s);
  }

  function utf8(buf) { return new TextDecoder('utf-8').decode(buf); }

  class LxBuffer extends Uint8Array {
    toString(encoding) {
      var enc = (encoding || 'utf-8').toLowerCase();
      if (enc === 'hex') {
        var hex = '';
        for (var i = 0; i < this.length; i++) hex += this[i].toString(16).padStart(2, '0');
        return hex;
      }
      if (enc === 'base64') return toB64(this);
      if (enc === 'latin1' || enc === 'binary' || enc === 'ascii') {
        var s = '';
        for (var i = 0; i < this.length; i++) s += String.fromCharCode(this[i]);
        return s;
      }
      return utf8(this);
    }
  }

  function lxRequest(url, options, callback) {
    options = options || {};
    var id = ++REQ_SEQ;
    return new Promise(function (resolve, reject) {
      REQ[id] = { resolve: resolve, reject: reject, callback: callback };
      try {
        LXNative.http(id, String(url), JSON.stringify({
          method: options.method || 'GET',
          headers: options.headers || {},
          body: options.body === undefined ? null : options.body,
          form: options.form || null,
          timeout: options.timeout || 0
        }));
      } catch (e) {
        delete REQ[id];
        reject(e);
      }
    });
  }

  window.__lx_http_done = function (id, payload) {
    var entry = REQ[id];
    if (!entry) return;
    delete REQ[id];
    var res;
    try { res = JSON.parse(payload); } catch (e) { res = { error: '返回内容无法解析' }; }
    if (res.error) {
      var err = new Error(res.error);
      if (entry.callback) { try { entry.callback(err); } catch (e2) {} }
      entry.reject(err);
      return;
    }
    var raw = res.raw == null ? '' : res.raw;
    var body = raw;
    try { body = JSON.parse(raw); } catch (e3) {}
    var resp = {
      statusCode: res.statusCode,
      statusMessage: '',
      headers: res.headers || {},
      bytes: raw.length,
      raw: raw,
      body: body
    };
    if (entry.callback) { try { entry.callback(null, resp, body); } catch (e4) {} }
    entry.resolve(resp);
  };

  window.__lx_invoke = function (id, payloadJson) {
    var payload = JSON.parse(payloadJson);
    var finished = false;
    var done = function (obj) {
      if (finished) return;
      finished = true;
      try { LXNative.invokeDone(id, JSON.stringify(obj)); } catch (e) {}
    };
    var handler = HANDLERS['request'];
    if (!handler) { done({ ok: false, error: '音源没有注册 request 回调' }); return; }
    var result;
    try {
      result = handler({ source: payload.source, action: payload.action, info: payload.info });
    } catch (e) {
      done({ ok: false, error: String((e && e.message) || e) });
      return;
    }
    Promise.resolve(result).then(function (value) {
      done({ ok: true, data: value === undefined ? null : value });
    }, function (e) {
      done({ ok: false, error: String((e && e.message) || e) });
    });
  };

  var utils = {
    crypto: {
      md5: function (input) { return LXNative.md5(String(input)); },
      randomBytes: function (size) { return fromB64(LXNative.randomBytes(size | 0)); },
      aesEncrypt: function (buffer, mode, key, iv) {
        return fromB64(LXNative.aes(toB64(buffer), toB64(key || ''), toB64(iv || ''), mode || 'aes-128-cbc', false));
      },
      aesDecrypt: function (buffer, mode, key, iv) {
        return fromB64(LXNative.aes(toB64(buffer), toB64(key || ''), toB64(iv || ''), mode || 'aes-128-cbc', true));
      },
      rsaEncrypt: function (buffer, key) {
        return fromB64(LXNative.rsa(toB64(buffer), String(key)));
      }
    },
    zlib: {
      inflate: function (data, options) {
        var out = fromB64(LXNative.zlib(toB64(data), true));
        return options && options.to === 'string' ? utf8(out) : out;
      },
      deflate: function (data, options) {
        var out = fromB64(LXNative.zlib(toB64(data), false));
        return options && options.to === 'string' ? toB64(out) : out;
      }
    },
    buffer: {
      from: function (value, encoding) {
        if (typeof value === 'string') {
          if (encoding === 'hex') {
            var out = new Uint8Array(Math.floor(value.length / 2));
            for (var i = 0; i < out.length; i++) out[i] = parseInt(value.substr(i * 2, 2), 16);
            return new LxBuffer(out);
          }
          if (encoding === 'base64') return fromB64(value);
          return new LxBuffer(new TextEncoder().encode(value));
        }
        return new LxBuffer(toBytes(value));
      },
      bufToString: function (buffer, encoding) {
        return new LxBuffer(toBytes(buffer)).toString(encoding);
      }
    },
    str2b64: function (text) { return btoa(unescape(encodeURIComponent(String(text)))); },
    b64toStr: function (b64) { return decodeURIComponent(escape(atob(String(b64)))); }
  };

  globalThis.lx = {
    version: '2.0.0',
    env: 'mobile',
    currentScriptInfo: { name: '', description: '', version: '', author: '', homepage: '' },
    EVENT_NAMES: { inited: 'inited', request: 'request', updateAlert: 'updateAlert' },
    on: function (name, handler) { HANDLERS[name] = handler; },
    send: function (name, data) {
      if (name === 'inited') {
        try { LXNative.inited(JSON.stringify(data || {})); } catch (e) {}
        return;
      }
      if (name === 'updateAlert') return;
    },
    request: lxRequest,
    utils: utils
  };

  window.onerror = function (message, source, line) {
    try { LXNative.failed(String(message) + ' @' + line); } catch (e) {}
    return false;
  };

  var rawLog = console.log;
  console.log = function () {
    try { LXNative.log(Array.prototype.map.call(arguments, function (v) { return String(v); }).join(' ')); } catch (e) {}
    rawLog.apply(console, arguments);
  };
})();
</script></body></html>
"""
    }
}

package pl.perkusja

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {
    private val host = "appassets.androidplatform.net" // domena zarezerwowana dla plików z apki, nic nie wychodzi do sieci
    private val key = UUID.randomUUID().toString()      // ramka YouTube nie zna klucza, więc nie użyje mostu
    private lateinit var web: WebView
    private lateinit var midi: Midi
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var recorder: Recorder
    private var files: ValueCallback<Array<Uri>>? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#0f3d3e")
        window.navigationBarColor = Color.parseColor("#0f3d3e")
        recorder = Recorder(this)
        midi = Midi(this,
            { s, a, b, t -> runOnUiThread { js("window.__midi&&__midi(${t / 1e6},$s,$a,$b)") } },
            { d -> runOnUiThread { js("window.__ports&&__ports(${JSONObject.quote(d)})") } })
        tts = TextToSpeech(this) { ok ->
            if (ok == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("pl", "PL")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = r >= TextToSpeech.LANG_AVAILABLE
            }
        }
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0f3d3e"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = true // potrzebne do odczytu wybranego pliku .mid
        web.settings.textZoom = 100
        web.addJavascriptInterface(Bridge(), "PerkNative")
        web.setWebViewClient(Client())
        web.setWebChromeClient(Chrome())
        setContentView(web)
        web.loadUrl("https://$host/index.html")
    }

    private fun js(code: String) = web.evaluateJavascript(code, null)

    override fun onStart() { super.onStart(); midi.start() }
    override fun onStop() { midi.stop(); recorder.stop(); tts?.stop(); super.onStop() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onPause() { web.onPause(); super.onPause() }
    override fun onDestroy() { tts?.shutdown(); web.destroy(); super.onDestroy() }

    override fun onBackPressed() {
        web.evaluateJavascript("window.__back?__back():false") { handled -> if (handled != "true") finish() }
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        js("window.__perm&&__perm(${results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED})")
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code != 2) return super.onActivityResult(code, result, data)
        val uri = if (result == RESULT_OK) data?.data else null
        files?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        files = null
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val u = request.url
            if (u.host != host) return null
            val name = (u.path ?: "/").trimStart('/').ifEmpty { "index.html" }
            return try {
                var bytes = assets.open(name).use { it.readBytes() }
                if (name.endsWith(".html")) {
                    val shim = assets.open("shim.js").use { it.readBytes() }.toString(Charsets.UTF_8).replace("__KEY__", key)
                    bytes = bytes.toString(Charsets.UTF_8).replaceFirst("<head>", "<head><script>$shim</script>").toByteArray(Charsets.UTF_8)
                }
                val type = if (name.endsWith(".html")) "text/html" else if (name.endsWith(".js")) "text/javascript" else "application/octet-stream"
                WebResourceResponse(type, "utf-8", ByteArrayInputStream(bytes))
            } catch (e: Exception) {
                WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
        }

        // Metoda z API 24; kompilujemy z API 23, więc bez "override", ale system i tak ją wywoła.
        @Suppress("unused") fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame || request.url.host == host) return false
            if (request.url.scheme == "https") try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (e: Exception) { }
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        // Mikrofon obsługuje Recorder; strona (i ramka YouTube) nie dostaje żadnych uprawnień.
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            files?.onReceiveValue(null)
            files = callback
            return try {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2); true
            } catch (e: Exception) { files = null; false }
        }
    }

    /** Most dla strony. Każde wywołanie wymaga klucza znanego tylko naszej stronie. */
    inner class Bridge {
        @JavascriptInterface fun now(k: String): Double = if (k == key) System.nanoTime() / 1e6 else 0.0
        @JavascriptInterface fun ports(k: String): String = if (k == key) midi.describe() else ""
        @JavascriptInterface fun send(k: String, bytes: String, atMs: Double) {
            if (k != key) return
            val b = bytes.split(',').mapNotNull { it.toIntOrNull()?.toByte() }.toByteArray()
            if (b.isNotEmpty()) midi.send(b, if (atMs > 0) (atMs * 1e6).toLong() else System.nanoTime())
        }
        @JavascriptInterface fun micAllowed(k: String): Boolean = k == key && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        @JavascriptInterface fun micAsk(k: String) { if (k == key) runOnUiThread { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) } }
        @JavascriptInterface fun recStart(k: String, seconds: Int): Boolean = micAllowed(k) && recorder.start(minOf(seconds, 120))
        @JavascriptInterface fun recStop(k: String) { if (k == key) recorder.stop() }
        @JavascriptInterface fun recSeconds(k: String): Double = if (k == key) recorder.seconds() else 0.0
        @JavascriptInterface fun recStartMs(k: String): Double = if (k == key) recorder.startMs else 0.0
        @JavascriptInterface fun recPart(k: String, i: Int): String = if (k == key) recorder.part(i) else ""
        @JavascriptInterface fun recClear(k: String) { if (k == key) recorder.clear() }
        @JavascriptInterface fun audioState(k: String): String = if (k == key) recorder.state() else ""
        @JavascriptInterface fun wireless(k: String): Boolean = k == key && recorder.wireless()
        @JavascriptInterface fun say(k: String, text: String) {
            if (k == key && ttsReady) runOnUiThread { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "p") }
        }
        @JavascriptInterface fun hush(k: String) { if (k == key) runOnUiThread { tts?.stop() } }
        @JavascriptInterface fun copy(k: String, text: String) {
            if (k == key) runOnUiThread { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip = ClipData.newPlainText("Raport", text) }
        }
    }
}

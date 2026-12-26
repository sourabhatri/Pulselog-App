package com.pulselog.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingExportContent: String? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(
                    this,
                    "Notifications denied — enable them in Alarms > Enable Notifications for lock-screen alerts.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    private val createDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            val content = pendingExportContent
            pendingExportContent = null
            if (uri != null && content != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(StandardCharsets.UTF_8))
                    }
                    Toast.makeText(this, "Export saved successfully.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileUploadCallback ?: return@registerForActivityResult
            fileUploadCallback = null
            val uris = if (result.resultCode == Activity.RESULT_OK) {
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            } else {
                null
            }
            callback.onReceiveValue(uris)
        }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        handleStopAlarmIntent(intent)

        // Apply system bar insets cleanly (especially important on Android 15 edge-to-edge)
        val root = findViewById<View>(R.id.rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            insets
        }

        webView = findViewById(R.id.webView)
        configureWebView()

        val fab = findViewById<FloatingActionButton>(R.id.fabAlarms)
        setupDraggableFab(fab)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        // Politely request POST_NOTIFICATIONS once on Android 13+
        requestNotificationPermissionIfNeeded()

        // Load bundled offline PulseLog web app (100% offline, zero 404 risk)
        webView.loadUrl(ASSET_URL)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleStopAlarmIntent(intent)
    }

    private fun handleStopAlarmIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_STOP_ALARM, false) == true) {
            AlarmService.stop(this)
        }
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val prefs = getSharedPreferences("pulselog_app_prefs", MODE_PRIVATE)
            val alreadyAsked = prefs.getBoolean("asked_notifications", false)
            if (!alreadyAsked &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                prefs.edit().putBoolean("asked_notifications", true).apply()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun launchTextExport(filename: String, content: String) {
        pendingExportContent = content
        val cleanName = filename.ifBlank { "pulselog-export.txt" }
        createDocumentLauncher.launch(cleanName)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true // Required for localStorage
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.addJavascriptInterface(WebAppBridge(this), "PulseLogNative")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    fileUploadCallback = null
                    false
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectExportShim()
            }
        }

        // Backup listener for direct data: URLs triggered by <a download>
        webView.setDownloadListener(DownloadListener { url, _, _, _, _ ->
            if (url != null && url.startsWith("data:")) {
                handleDataUrlExport("pulselog-export.txt", url)
            }
        })
    }

    /**
     * Intercepts blob:/data: <a download> clicks inside WebView so existing HTML .txt exports
     * work seamlessly on Android without modifying the PulseLog UI code.
     */
    private fun injectExportShim() {
        val shim = """
            (function() {
              if (window.__pulselogExportShimInstalled) return;
              window.__pulselogExportShimInstalled = true;
              var blobCache = new Map();
              var origCreateObjectURL = URL.createObjectURL;
              URL.createObjectURL = function(obj) {
                var url = origCreateObjectURL.call(URL, obj);
                try {
                  if (obj instanceof Blob) blobCache.set(url, obj);
                } catch (e) {}
                return url;
              };
              var origRevokeObjectURL = URL.revokeObjectURL;
              URL.revokeObjectURL = function(url) {
                // Delay cleanup briefly so async FileReader finishes after a.click()
                setTimeout(function() { blobCache.delete(url); }, 3000);
                return origRevokeObjectURL.call(URL, url);
              };
              var origClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function() {
                try {
                  var href = this.getAttribute('href') || this.href || '';
                  var name = this.getAttribute('download') || 'pulselog-export.txt';
                  if (href.indexOf('blob:') === 0 && window.PulseLogNative) {
                    var cached = blobCache.get(href);
                    if (cached) {
                      var reader = new FileReader();
                      reader.onload = function() {
                        window.PulseLogNative.saveTextFile(name, String(reader.result || ''));
                      };
                      reader.readAsText(cached);
                      return;
                    }
                    var xhr = new XMLHttpRequest();
                    xhr.open('GET', href, true);
                    xhr.responseType = 'blob';
                    xhr.onload = function() {
                      var r = new FileReader();
                      r.onload = function() {
                        window.PulseLogNative.saveTextFile(name, String(r.result || ''));
                      };
                      r.readAsText(xhr.response);
                    };
                    xhr.send();
                    return;
                  }
                  if (href.indexOf('data:') === 0 && window.PulseLogNative) {
                    var comma = href.indexOf(',');
                    if (comma > -1) {
                      var meta = href.slice(0, comma);
                      var payload = href.slice(comma + 1);
                      var text = meta.indexOf(';base64') > -1
                        ? new TextDecoder().decode(Uint8Array.from(atob(payload), function(c) { return c.charCodeAt(0); }))
                        : decodeURIComponent(payload);
                      window.PulseLogNative.saveTextFile(name, text);
                      return;
                    }
                  }
                } catch (e) {}
                return origClick.apply(this, arguments);
              };
            })();
        """.trimIndent()
        webView.evaluateJavascript(shim, null)
    }

    private fun handleDataUrlExport(filename: String, dataUrl: String) {
        val comma = dataUrl.indexOf(',')
        if (comma == -1) return
        val meta = dataUrl.substring(0, comma)
        val payload = dataUrl.substring(comma + 1)
        val text = try {
            if (meta.contains(";base64", ignoreCase = true)) {
                String(Base64.decode(payload, Base64.DEFAULT), StandardCharsets.UTF_8)
            } else {
                URLDecoder.decode(payload, StandardCharsets.UTF_8.name())
            }
        } catch (_: Exception) {
            payload
        }
        launchTextExport(filename, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDraggableFab(fab: FloatingActionButton) {
        var downX = 0f
        var downY = 0f
        var dX = 0f
        var dY = 0f
        var moved = false

        fab.setOnTouchListener { v, event ->
            val parent = v.parent as View
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dX = v.x - event.rawX
                    dY = v.y - event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaX = abs(event.rawX - downX)
                    val deltaY = abs(event.rawY - downY)
                    if (deltaX > 12 || deltaY > 12) moved = true
                    if (moved) {
                        val newX = (event.rawX + dX).coerceIn(0f, (parent.width - v.width).toFloat())
                        val newY = (event.rawY + dY).coerceIn(0f, (parent.height - v.height).toFloat())
                        v.x = newX
                        v.y = newY
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        AlarmsSheetDialog.show(this)
                    }
                    true
                }
                else -> false
            }
        }
    }

    companion object {
        const val ASSET_URL = "file:///android_asset/index.html"
        const val EXTRA_STOP_ALARM = "extra_stop_alarm"
    }
}

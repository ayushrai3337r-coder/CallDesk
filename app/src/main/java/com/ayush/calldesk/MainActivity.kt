package com.ayush.calldesk

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView

    private fun needed(): Array<String> {
        val l = mutableListOf(
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CALL_LOG, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l.toTypedArray()
    }
    private fun granted() = needed().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun syncService() {
        val on = Store.settings(this).optBoolean("enabled")
        val i = Intent(this, GuardService::class.java)
        if (on && granted()) startForegroundService(i) else stopService(i)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = Color.parseColor("#FFFFFF")
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.navigationBarColor = Color.parseColor("#FFFFFF")
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#F4F5F7"))
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            domStorageEnabled = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
        }
        web.addJavascriptInterface(Bridge(), "Native")
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
        syncService()
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { syncService() }

    inner class Bridge {
        @JavascriptInterface fun calls(): String = Store.calls(this@MainActivity).toString()
        @JavascriptInterface fun settings(): String = Store.settings(this@MainActivity).toString()
        @JavascriptInterface fun save(json: String) {
            JSONObject(json); Store.saveSettings(this@MainActivity, json); runOnUiThread { syncService() }
        }
        @JavascriptInterface fun perms(): Boolean = granted()
        @JavascriptInterface fun ask() { runOnUiThread { requestPermissions(needed(), 1) } }
        @JavascriptInterface fun status(): String {
            val pw = getSystemService(POWER_SERVICE) as PowerManager
            val en = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            return JSONObject().put("perms", granted())
                .put("battery", pw.isIgnoringBatteryOptimizations(packageName))
                .put("access", en.contains(packageName)).toString()
        }
        @JavascriptInterface fun access() {
            runOnUiThread { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        @JavascriptInterface fun battery() {
            runOnUiThread { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        @JavascriptInterface fun audio(id: String): String {
            val a = Store.calls(this@MainActivity)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (o.getString("id") == id && o.optString("file").isNotEmpty()) {
                    val f = File(Store.recDir(this@MainActivity), o.getString("file"))
                    if (f.exists()) return Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                }
            }
            return ""
        }
        @JavascriptInterface fun del(id: String) { Store.delete(this@MainActivity, id) }
        @JavascriptInterface fun hasPin(): Boolean = Store.hasPin(this@MainActivity)
        @JavascriptInterface fun checkPin(p: String): Boolean = Store.checkPin(this@MainActivity, p)
        @JavascriptInterface fun setPin(p: String) { Store.setPin(this@MainActivity, p) }
    }
}

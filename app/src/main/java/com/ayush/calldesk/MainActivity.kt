package com.ayush.calldesk

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.CallLog
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Base64
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var pending = ""

    private fun needed(): Array<String> {
        val l = mutableListOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l.toTypedArray()
    }
    private fun granted() = needed().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun roleHeld(): Boolean =
        if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
        else getSystemService(TelecomManager::class.java).defaultDialerPackage == packageName

    private fun grab(i: Intent?) { pending = i?.data?.schemeSpecificPart ?: "" }
    private fun js(code: String) { web.evaluateJavascript(code, null) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.parseColor("#F3F4F9")
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        grab(intent)
        web = WebView(this)
        web.setBackgroundColor(Color.WHITE)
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
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i); grab(i); js("window.prefill&&window.prefill()")
    }

    override fun onResume() { super.onResume(); js("window.refresh&&window.refresh()") }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { js("window.refresh&&window.refresh()") }

    inner class Bridge {
        @JavascriptInterface fun calls(): String = Store.calls(this@MainActivity).toString()
        @JavascriptInterface fun settings(): String = Store.settings(this@MainActivity).toString()
        @JavascriptInterface fun save(json: String) { JSONObject(json); Store.saveSettings(this@MainActivity, json) }
        @JavascriptInterface fun status(): String {
            val pw = getSystemService(POWER_SERVICE) as PowerManager
            return JSONObject().put("perms", granted()).put("role", roleHeld())
                .put("battery", pw.isIgnoringBatteryOptimizations(packageName)).toString()
        }
        @JavascriptInterface fun ask() { runOnUiThread { requestPermissions(needed(), 1) } }
        @JavascriptInterface fun role() {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= 29)
                    startActivityForResult(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_DIALER), 7)
                else startActivity(Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName))
            }
        }
        @JavascriptInterface fun battery() {
            runOnUiThread { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        @JavascriptInterface fun initial(): String { val p = pending; pending = ""; return p }
        @JavascriptInterface fun dial(n: String) {
            val num = n.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            if (num.isEmpty()) return
            runOnUiThread {
                if (!has(Manifest.permission.CALL_PHONE)) { requestPermissions(needed(), 1); return@runOnUiThread }
                try { getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", num, null), Bundle()) }
                catch (e: Exception) { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", num, null))) }
            }
        }
        @JavascriptInterface fun recents(): String {
            val out = JSONArray()
            if (!has(Manifest.permission.READ_CALL_LOG)) return out.toString()
            try {
                val q = Bundle().apply {
                    putInt(ContentResolver.QUERY_ARG_LIMIT, 60)
                    putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(CallLog.Calls.DATE))
                    putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                }
                val cols = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE)
                contentResolver.query(CallLog.Calls.CONTENT_URI, cols, q, null)?.use { c ->
                    while (c.moveToNext()) out.put(JSONObject().put("n", c.getString(0) ?: "")
                        .put("name", c.getString(1) ?: "").put("t", c.getInt(2)).put("d", c.getLong(3)))
                }
            } catch (e: Exception) { }
            return out.toString()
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

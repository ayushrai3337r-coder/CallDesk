package com.ayush.calldesk

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object Store {
    private fun p(c: Context) = c.getSharedPreferences("cd", Context.MODE_PRIVATE)
    private fun f(c: Context) = File(c.filesDir, "calls.json")
    fun recDir(c: Context) = File(c.filesDir, "rec").also { it.mkdirs() }

    private const val GREETING = "Hello, this is Ayush's personal assistant. Ayush isn't available at the moment. May I know your name, and the reason for your call? Please speak after the beep."

    fun settings(c: Context): JSONObject {
        val s = p(c).getString("settings2", null)
        if (s != null) return JSONObject(s)
        return JSONObject()
            .put("enabled", false).put("ringSeconds", 15).put("recordSeconds", 30)
            .put("lang", "en-IN").put("route", "voice").put("greeting", GREETING)
    }
    fun saveSettings(c: Context, json: String) { p(c).edit().putString("settings2", json).apply() }

    fun calls(c: Context): JSONArray = if (f(c).exists()) JSONArray(f(c).readText()) else JSONArray()

    @Synchronized fun add(c: Context, o: JSONObject) {
        val a = calls(c); val n = JSONArray(); n.put(o)
        for (i in 0 until a.length()) n.put(a.get(i))
        f(c).writeText(n.toString())
    }

    @Synchronized fun delete(c: Context, id: String) {
        val a = calls(c); val n = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.getString("id") == id) File(recDir(c), o.optString("file")).delete() else n.put(o)
        }
        f(c).writeText(n.toString())
    }

    private fun hash(pin: String) = MessageDigest.getInstance("SHA-256")
        .digest(("calldesk:$pin").toByteArray()).joinToString("") { "%02x".format(it) }
    fun hasPin(c: Context) = p(c).getString("pin", "")!!.isNotEmpty()
    fun setPin(c: Context, pin: String) { p(c).edit().putString("pin", if (pin.isEmpty()) "" else hash(pin)).apply() }
    fun checkPin(c: Context, pin: String) = p(c).getString("pin", "") == hash(pin)
}

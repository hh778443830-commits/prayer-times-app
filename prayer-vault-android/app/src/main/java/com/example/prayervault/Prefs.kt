package com.example.prayervault

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ShortcutItem(
    val id: String,
    val name: String,
    val url: String,
    val packageName: String = ""
)

object Prefs {
    private const val FILE = "prayer_vault_prefs"
    private const val KEY_CITY = "city"
    private const val KEY_COUNTRY = "country"
    private const val KEY_METHOD = "method"
    private const val KEY_PIN = "pin"
    private const val KEY_SHORTCUTS = "shortcuts"

    fun getCity(ctx: Context): String = p(ctx).getString(KEY_CITY, "") ?: ""
    fun getCountry(ctx: Context): String = p(ctx).getString(KEY_COUNTRY, "") ?: ""
    fun getMethod(ctx: Context): String = p(ctx).getString(KEY_METHOD, "4") ?: "4"
    fun getPin(ctx: Context): String = p(ctx).getString(KEY_PIN, "1234") ?: "1234"

    fun saveSettings(ctx: Context, city: String, country: String, method: String, pin: String?) {
        val e = p(ctx).edit()
        e.putString(KEY_CITY, city.trim())
        e.putString(KEY_COUNTRY, country.trim())
        e.putString(KEY_METHOD, method)
        if (!pin.isNullOrBlank()) e.putString(KEY_PIN, pin.trim())
        e.apply()
    }

    fun getShortcuts(ctx: Context): MutableList<ShortcutItem> {
        val raw = p(ctx).getString(KEY_SHORTCUTS, null) ?: return defaultShortcuts().toMutableList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<ShortcutItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ShortcutItem(
                        id = o.optString("id", System.currentTimeMillis().toString() + i),
                        name = o.optString("name", ""),
                        url = o.optString("url", ""),
                        packageName = o.optString("packageName", "")
                    )
                )
            }
            if (list.isEmpty()) defaultShortcuts().toMutableList() else list
        } catch (_: Exception) {
            defaultShortcuts().toMutableList()
        }
    }

    fun saveShortcuts(ctx: Context, items: List<ShortcutItem>) {
        val arr = JSONArray()
        items.forEach {
            val o = JSONObject()
            o.put("id", it.id)
            o.put("name", it.name)
            o.put("url", it.url)
            o.put("packageName", it.packageName)
            arr.put(o)
        }
        p(ctx).edit().putString(KEY_SHORTCUTS, arr.toString()).apply()
    }

    fun defaultShortcuts(): List<ShortcutItem> = listOf(
        ShortcutItem("wa", "WhatsApp Web", "https://web.whatsapp.com/", "com.whatsapp"),
        ShortcutItem("tt", "TikTok", "https://www.tiktok.com/", "com.zhiliaoapp.musically"),
        ShortcutItem("yt", "YouTube", "https://www.youtube.com/", "com.google.android.youtube"),
        ShortcutItem("tg", "Telegram", "https://web.telegram.org/", "org.telegram.messenger")
    )

    private fun p(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

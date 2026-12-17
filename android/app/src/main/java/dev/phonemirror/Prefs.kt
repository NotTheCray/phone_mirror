package dev.phonemirror

import android.content.Context
import java.util.UUID

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("phonemirror", Context.MODE_PRIVATE)

    val deviceId: String
        get() = sp.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
            sp.edit().putString("deviceId", it).apply()
        }

    var lastPcId: String?
        get() = sp.getString("lastPcId", null)
        set(v) = sp.edit().putString("lastPcId", v).apply()

    /** "pc_only" | "both" */
    var audioMode: String
        get() = sp.getString("audioMode", "both")!!
        set(v) = sp.edit().putString("audioMode", v).apply()

    /** "sharp" | "smooth" | "fast" | "saver" */
    var preset: String
        get() = sp.getString("preset", "sharp")!!
        set(v) = sp.edit().putString("preset", v).apply()

    /** Package names of apps that are blacked out on the PC while visible. */
    var privateApps: Set<String>
        get() = sp.getStringSet("privateApps", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("privateApps", v.toSet()).apply()
}

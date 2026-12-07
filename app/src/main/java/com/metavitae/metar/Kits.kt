package com.metavitae.metar

import android.content.Context
import com.metavitae.metar.engine.Blueprint
import com.metavitae.metar.engine.Hardware

/** the kit shelf, easiest first; each kit is one blueprint file in assets/kits */
object Kits {
    val ORDER = listOf("windmill", "ladybug", "lighthouse")
    private val cache = HashMap<String, Blueprint>()
    private var hw: Hardware? = null
    /** the shared fastener catalogue (assets/hardware.json) */
    fun hardware(c: Context): Hardware = hw ?: Hardware.parse(c.assets.open("hardware.json").bufferedReader().use { it.readText() }).also { hw = it }
    fun get(c: Context, id: String): Blueprint = cache.getOrPut(id) {
        Blueprint.parse(c.assets.open("kits/$id.json").bufferedReader().use { it.readText() }, hardware(c))
    }
    fun prefs(c: Context) = c.getSharedPreferences("metar", Context.MODE_PRIVATE)
}

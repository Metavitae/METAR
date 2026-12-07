package com.metavitae.metar

import android.content.Context
import com.metavitae.metar.engine.Blueprint
import com.metavitae.metar.engine.Hardware

/** the kit shelf, easiest first; each kit is one blueprint file in assets/kits */
object Kits {
    val ORDER = listOf("windmill", "ladybug", "lighthouse", "skylark", "eagle")
    private val cache = HashMap<String, Blueprint>()
    private var hw: Hardware? = null
    /** the shared fastener catalogue (assets/hardware.json) */
    fun hardware(c: Context): Hardware = hw ?: Hardware.parse(c.assets.open("hardware.json").bufferedReader().use { it.readText() }).also { hw = it }
    private val stamps = HashMap<String, Int>()
    fun get(c: Context, id: String): Blueprint = cache.getOrPut(id) {
        val text = c.assets.open("kits/$id.json").bufferedReader().use { it.readText() }
        stamps[id] = text.hashCode()
        Blueprint.parse(text, hardware(c))
    }
    /** where a build in progress is saved: tied to this exact kit file, so a redesigned kit starts fresh */
    fun runKey(c: Context, id: String): String { get(c, id); return "run_${id}_${stamps[id]}" }
    fun prefs(c: Context) = c.getSharedPreferences("metar", Context.MODE_PRIVATE)
}

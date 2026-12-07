package com.metavitae.metar

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** what happened, in plain words: logcat (tag METAR) and diary.txt (Android/data/com.metavitae.metar/files) for reading play-tests afterwards */
object Diary {
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    @Synchronized fun write(ctx: Context, line: String) {
        Log.i("METAR", line)
        runCatching {
            val f = File(ctx.getExternalFilesDir(null), "diary.txt")
            if (f.length() > 400_000) f.renameTo(File(ctx.getExternalFilesDir(null), "diary-old.txt"))
            f.appendText(fmt.format(Date()) + "  " + line + "\n")
        }
    }
}

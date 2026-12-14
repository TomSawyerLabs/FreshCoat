package com.tomsawyerlabs.freshcoat.preview

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.io.File

/**
 * Debug builds only: the made-up main screen on a device or emulator, where
 * effects run and a camera really plays. `--es rtsp_url rtsp://…` points its
 * cameras at a real stream, and `--es dashboard /data/local/tmp/site.json`
 * draws a real `freshcoat-config` dashboard (as HA exports it) with made-up
 * states. Both stay out of the repo:
 *
 * `adb shell am start -n com.tomsawyerlabs.freshcoat/.preview.PreviewActivity --es dashboard /data/local/tmp/site.json`
 */
class PreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rtspUrl = intent.getStringExtra("rtsp_url")
        val dashboard = intent.getStringExtra("dashboard")?.let { File(it).readText() }
        setContent { MainOnDevice(rtspUrl, dashboard) }
    }
}

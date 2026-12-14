package com.tomsawyerlabs.freshcoat.preview

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

/**
 * Debug builds only: the made-up main screen on a device or emulator, where
 * effects run and a camera really plays. `--es rtsp_url rtsp://…` points its
 * cameras at a real stream (kept out of the repo):
 *
 * `adb shell am start -n com.tomsawyerlabs.freshcoat/.preview.PreviewActivity --es rtsp_url rtsp://…`
 */
class PreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rtspUrl = intent.getStringExtra("rtsp_url")
        setContent { MainOnDevice(rtspUrl) }
    }
}

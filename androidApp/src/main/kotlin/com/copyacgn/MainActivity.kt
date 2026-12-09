// Modified by CopyACGN V1-A (2026-12-09): launch the local-video Activity.
package com.copyacgn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.copyacgn.media.local.LocalVideoLibraryActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            App(onOpenLocalVideos = {
                startActivity(Intent(this, LocalVideoLibraryActivity::class.java))
            })
        }
    }
}

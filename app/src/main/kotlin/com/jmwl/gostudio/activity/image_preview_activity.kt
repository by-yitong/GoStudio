package com.jmwl.gostudio.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jmwl.gostudio.ui.screens.image.image_preview_screen
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File

class image_preview_activity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val file = intent.getStringExtra(EXTRA_FILE)?.let(::File)
        if (file == null) {
            finish()
            return
        }
        setContent {
            app_theme_provider {
                image_preview_screen(file = file, on_back = { finish() })
            }
        }
    }

    companion object {
        private const val EXTRA_FILE = "file"

        fun intent(context: Context, file: File): Intent =
            Intent(context, image_preview_activity::class.java).putExtra(EXTRA_FILE, file.absolutePath)
    }
}

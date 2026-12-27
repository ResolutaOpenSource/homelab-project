package com.rackpocket.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rackpocket.app.ui.AppNav
import com.rackpocket.app.ui.kit.RackTheme

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) Rack.prefs.applyLanguage()
        setContent {
            val theme by Rack.prefs.theme.collectAsStateWithLifecycle()
            RackTheme(theme) { AppNav() }
        }
    }
}

package com.example.levelgauge

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.levelgauge.ui.LevelGaugeApp

class MainActivity : ComponentActivity() {
    private val app get() = application as GaugeApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A level gauge is looked at while you move ramps: don't let the screen sleep.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { LevelGaugeApp(app.client, app.settings) }
    }

    override fun onStart() {
        super.onStart()
        if (app.client.hasPermissions()) app.client.start()
    }

    override fun onStop() {
        app.client.stop()
        super.onStop()
    }
}

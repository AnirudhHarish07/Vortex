package com.vortex.lifeline

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.vortex.lifeline.ui.LifeLineApp
import com.vortex.lifeline.ui.LifeLineTheme
import com.vortex.lifeline.util.LocaleHelper
import com.vortex.lifeline.util.ShakeDetector
import org.osmdroid.config.Configuration

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val shake = ShakeDetector { vm.onShake() }
    private lateinit var sensors: SensorManager

    // Apply the in-app language (English / Tamil / Hindi) to everything this activity shows.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status and navigation bars; the ocean background fills the whole screen.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // osmdroid keeps its tile cache in app storage; it needs a user agent to fetch tiles.
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
        }
        sensors = getSystemService(SensorManager::class.java)
        setContent { LifeLineTheme { LifeLineApp(vm) } }
    }

    override fun onResume() {
        super.onResume()
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(shake, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        super.onPause()
        sensors.unregisterListener(shake)
    }
}

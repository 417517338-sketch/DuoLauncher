package com.mycompany.iduo

import android.graphics.Color
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.launch

/**
 * Debug-only probe that pairs the public hinge-angle sensor with the Jetpack WindowManager
 * folding feature and the live window size. Nothing here ships in the release variant.
 */
class FoldFeatureProbe : ComponentActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var hingeSensor: Sensor? = null
    private var sensorRegistered = false

    @Volatile private var lastAngle = Float.NaN
    @Volatile private var lastAccuracy = 0
    @Volatile private var lastSensorNs = 0L
    @Volatile private var lastFeatureSummary = "none"
    @Volatile private var featureEvents = 0

    private lateinit var detailView: TextView
    private var samples = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorManager = getSystemService(SensorManager::class.java)
        hingeSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
        buildContent()
        observeFoldingFeatures()
        Log.i(TAG, "event=probeStart session=$SESSION hingeAvailable=${hingeSensor != null}")
    }

    override fun onStart() {
        super.onStart()
        val sensor = hingeSensor
        sensorRegistered = sensor != null && sensorManager.registerListener(
            this, sensor, SensorManager.SENSOR_DELAY_FASTEST, 0,
        )
        Log.i(TAG, "event=probeStart session=$SESSION hingeRegistered=$sensorRegistered")
    }

    override fun onResume() {
        super.onResume()
        val ticker = object : Runnable {
            override fun run() {
                sample()
                window.decorView.postDelayed(this, SAMPLE_MS)
            }
        }
        window.decorView.post(ticker)
    }

    override fun onStop() {
        if (sensorRegistered) sensorManager.unregisterListener(this)
        sensorRegistered = false
        super.onStop()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_HINGE_ANGLE || event.values.isEmpty()) return
        lastAngle = event.values[0]
        lastAccuracy = event.accuracy
        lastSensorNs = event.timestamp
        Log.i(
            TAG,
            "event=hinge session=$SESSION count=${++hingeCount} timestampNs=${event.timestamp} " +
                "receivedElapsedNs=${SystemClock.elapsedRealtimeNanos()} wallMs=${System.currentTimeMillis()} " +
                "degrees=${formatAngle(lastAngle)} accuracy=$lastAccuracy source=TYPE_HINGE_ANGLE",
        )
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        lastAccuracy = accuracy
    }

    /** Pairs the latest hinge angle with the window size that was active at that instant. */
    private fun sample() {
        val metrics = getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds
        val displayMetrics = resources.displayMetrics
        val config = resources.configuration
        samples++
        val angle = if (lastAngle.isFinite()) formatAngle(lastAngle) else "NaN"
        Log.i(
            TAG,
            "event=sample session=$SESSION idx=$samples wallMs=${System.currentTimeMillis()} " +
                "elapsedNs=${SystemClock.elapsedRealtimeNanos()} degrees=$angle accuracy=$lastAccuracy " +
                "sensorTimestampNs=$lastSensorNs windowPx=${metrics.width()}x${metrics.height()} " +
                "windowDp=${metrics.width() / displayMetrics.density}x${metrics.height() / displayMetrics.density} " +
                "configDp=${config.screenWidthDp}x${config.screenHeightDp} densityDpi=${displayMetrics.densityDpi} " +
                "feature=$lastFeatureSummary featureEvents=$featureEvents",
        )
        if (::detailView.isInitialized) {
            detailView.text = buildString {
                appendLine("DUO FOLD FEATURE PROBE  •  debug only")
                appendLine("session: $SESSION")
                appendLine("hinge: ${if (lastAngle.isFinite()) "${formatAngle(lastAngle)}°" else "—"}  samples: $samples")
                appendLine("window: ${metrics.width()}x${metrics.height()} px")
                appendLine("config: ${config.screenWidthDp}dp  @${displayMetrics.densityDpi}dpi")
                appendLine()
                appendLine(lastFeatureSummary)
            }
        }
    }

    private fun observeFoldingFeatures() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    WindowInfoTracker.getOrCreate(this@FoldFeatureProbe)
                        .windowLayoutInfo(this@FoldFeatureProbe)
                        .collect { layout ->
                            val folds = layout.displayFeatures.filterIsInstance<FoldingFeature>()
                            featureEvents++
                            if (folds.isEmpty()) {
                                lastFeatureSummary = "noFoldingFeature"
                                Log.i(
                                    TAG,
                                    "event=foldingFeature session=$SESSION idx=$featureEvents features=0 " +
                                        "summary=noFoldingFeature displayFeatures=${layout.displayFeatures.size}",
                                )
                            } else {
                                folds.forEach { feature ->
                                    // androidx.window 1.5.1 的 FoldingFeature 没有 isFlat/size 属性，
                                    // flat 由 state 推导，尺寸用 bounds 表达。
                                    val summary = "state=${stateName(feature.state)} separating=${feature.isSeparating} " +
                                        "flatDerived=${feature.state == FoldingFeature.State.FLAT} " +
                                        "orientation=${orientationName(feature.orientation)} " +
                                        "occlusion=${occlusionName(feature.occlusionType)} " +
                                        "bounds=${feature.bounds}"
                                    lastFeatureSummary = summary
                                    Log.i(
                                        TAG,
                                        "event=foldingFeature session=$SESSION idx=$featureEvents features=${folds.size} " +
                                            "summary=[$summary] wallMs=${System.currentTimeMillis()}",
                                    )
                                }
                            }
                        }
                } catch (error: Throwable) {
                    Log.w(TAG, "event=foldingFeatureError session=$SESSION error=${error.javaClass.name} message=${error.message}")
                }
            }
        }
    }

    private fun buildContent() {
        detailView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.START
            setTextIsSelectable(true)
        }
        setContentView(ScrollView(this).apply {
            addView(LinearLayout(this@FoldFeatureProbe).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xff102833.toInt())
                addView(detailView, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ))
            })
        })
    }

    private fun stateName(state: FoldingFeature.State): String = when (state) {
        FoldingFeature.State.HALF_OPENED -> "HALF_OPENED"
        FoldingFeature.State.FLAT -> "FLAT"
        else -> "UNKNOWN"
    }

    private fun orientationName(orientation: FoldingFeature.Orientation): String = when (orientation) {
        FoldingFeature.Orientation.HORIZONTAL -> "HORIZONTAL"
        FoldingFeature.Orientation.VERTICAL -> "VERTICAL"
        else -> "UNKNOWN"
    }

    private fun occlusionName(occlusion: FoldingFeature.OcclusionType): String = when (occlusion) {
        FoldingFeature.OcclusionType.NONE -> "NONE"
        FoldingFeature.OcclusionType.FULL -> "FULL"
        else -> "UNKNOWN"
    }

    private fun formatAngle(angle: Float) = String.format(java.util.Locale.US, "%.3f", angle)

    companion object {
        private const val TAG = "DuoFoldFeature"
        private const val SESSION = "w0"
        private const val SAMPLE_MS = 100L
        private var hingeCount = 0
    }
}

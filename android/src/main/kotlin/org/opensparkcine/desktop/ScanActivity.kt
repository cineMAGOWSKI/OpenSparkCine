package org.opensparkcine.desktop

// Points the phone at the camera's Wi-Fi screen and reads the network name and password off it.

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.opencapture.monitorui.MonitorAppTheme
import com.opencapture.monitorui.MonitorPalette
import com.opencapture.monitorui.MonitorTypography
import com.opencapture.monitorui.settings.MonitorSettingsActionPill
import org.opensparkcine.pixboom.WifiCredentials
import org.opensparkcine.pixboom.parseCameraWifiText
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** A lit screen in a dim room blows out at normal exposure, so we start this far below it (in EV). */
private const val SCREEN_EXPOSURE = -2.0f

/** Reads in a row that must agree before we believe them. */
private const val AGREEMENT = 3

class ScanActivity : ComponentActivity() {
    private val preview by lazy { PreviewView(this) }
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private var candidate: WifiCredentials? = null
    private var agreed = 0

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else finish()
    }

    /** Null while the camera looks for the text; then what goes into the form. */
    private var found by mutableStateOf<Pair<String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Draws the preview in the view hierarchy, so the cards can sit on top of it.
        preview.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        setContent { MonitorAppTheme { Screen() } }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else permission.launch(Manifest.permission.CAMERA)
    }

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val form = found
            if (form == null) AndroidView({ preview }, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                if (form == null) {
                    Card(Modifier.align(Alignment.TopCenter)) {
                        Heading("Scan the camera Wi-Fi screen")
                        Note("Fill the frame with SSID and Password. Tap to focus.")
                    }
                    Card(Modifier.align(Alignment.BottomCenter)) {
                        Actions {
                            MonitorSettingsActionPill("Type it instead") { showForm(null) }
                            MonitorSettingsActionPill("Wi-Fi settings") { openSystemWifi() }
                            MonitorSettingsActionPill("Cancel") { finish() }
                        }
                    }
                } else {
                    Form(form.first, form.second, Modifier.align(Alignment.Center))
                }
            }
        }
    }

    @Composable
    private fun Form(readName: String, readPassword: String, modifier: Modifier) {
        var name by remember { mutableStateOf(readName) }
        var password by remember { mutableStateOf(readPassword) }
        // What Android accepts for a WPA2 network; an empty password means an open one.
        val valid = name.isNotBlank() && (password.isBlank() || password.trim().length in 8..63)
        Card(modifier.verticalScroll(rememberScrollState())) {
            Heading("Camera Wi-Fi")
            Field("Network (SSID)", name) { name = it }
            Field("Password", password) { password = it }
            Actions {
                MonitorSettingsActionPill("Connect", enabled = valid) { deliver(name.trim(), password.trim()) }
                MonitorSettingsActionPill("Scan again") { rescan() }
                MonitorSettingsActionPill("Wi-Fi settings") { openSystemWifi() }
                MonitorSettingsActionPill("Cancel") { finish() }
            }
        }
    }

    @Composable
    private fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
        Column(
            modifier.widthIn(max = 460.dp).fillMaxWidth()
                .background(MonitorPalette.surface.copy(alpha = .92f), RoundedCornerShape(16.dp))
                .border(1.dp, MonitorPalette.border, RoundedCornerShape(16.dp))
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Actions(content: @Composable () -> Unit) {
        // Wraps to a second line rather than leaving the card.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) { content() }
    }

    @Composable
    private fun Heading(text: String) {
        Text(text, style = MonitorTypography.text(16f, FontWeight.SemiBold), textAlign = TextAlign.Center)
    }

    @Composable
    private fun Note(text: String) {
        Text(text, style = MonitorTypography.text(12f), color = MonitorPalette.muted, textAlign = TextAlign.Center)
    }

    @Composable
    private fun Field(label: String, value: String, onChange: (String) -> Unit) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MonitorTypography.text(11f), color = MonitorPalette.muted)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MonitorTypography.readout(15f),
                cursorBrush = SolidColor(MonitorPalette.accent),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
                    .border(1.dp, MonitorPalette.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }

    private fun showForm(wifi: WifiCredentials?) {
        if (found != null) return
        ProcessCameraProvider.getInstance(this).get().unbindAll()
        found = (wifi?.ssid ?: intent.getStringExtra("ssid") ?: "pixboom-spark") to wifi?.password.orEmpty()
    }

    private fun rescan() {
        found = null
        candidate = null
        agreed = 0
        startCamera()
    }

    private fun openSystemWifi() {
        setResult(RESULT_OK, Intent().putExtra("system", true))
        finish()
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val view = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            // Small text needs more pixels than the 640x480 default.
            val size = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(android.util.Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            ).build()
            val analysis = ImageAnalysis.Builder().setResolutionSelector(size)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(mainExecutor, ::read)
            val provider = future.get()
            provider.unbindAll()
            val camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, view, analysis)

            val exposure = camera.cameraInfo.exposureState
            if (exposure.isExposureCompensationSupported) {
                val index = (SCREEN_EXPOSURE / exposure.exposureCompensationStep.toFloat()).roundToInt()
                camera.cameraControl.setExposureCompensationIndex(
                    index.coerceIn(exposure.exposureCompensationRange.lower, exposure.exposureCompensationRange.upper),
                )
            }
            // Meter on the middle, where the screen is; focus stays continuous until a tap.
            preview.post {
                val centre = preview.meteringPointFactory.createPoint(preview.width / 2f, preview.height / 2f)
                camera.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(centre, FocusMeteringAction.FLAG_AE).disableAutoCancel().build(),
                )
            }
            preview.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    val point = preview.meteringPointFactory.createPoint(event.x, event.y)
                    camera.cameraControl.startFocusAndMetering(
                        FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(5, TimeUnit.SECONDS).build(),
                    )
                }
                true
            }
        }, mainExecutor)
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun read(frame: ImageProxy) {
        val image = frame.image ?: return frame.close()
        recognizer.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
            .addOnSuccessListener { result ->
                val wifi = parseCameraWifiText(result.text) ?: return@addOnSuccessListener
                agreed = if (wifi == candidate) agreed + 1 else 1
                candidate = wifi
                if (agreed == AGREEMENT) showForm(wifi)
            }
            .addOnCompleteListener { frame.close() }
    }

    private fun deliver(ssid: String, password: String) {
        setResult(RESULT_OK, Intent().putExtra("ssid", ssid).putExtra("password", password))
        finish()
    }

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }
}

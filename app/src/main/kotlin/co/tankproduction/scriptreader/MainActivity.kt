package co.tankproduction.scriptreader

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private lateinit var prompter: Prompter
    private val microphone = registerForActivityResult(RequestPermission()) { prompter.onPermission(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        prompter = Prompter(this)
        prompter.askPermission = { microphone.launch(Manifest.permission.RECORD_AUDIO) }
        if (savedInstanceState == null) takeShared(intent)
        setContent { ReaderApp(prompter, ::hideBars) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    private fun hideBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStop() {
        super.onStop()
        prompter.leave()
    }

    private fun takeShared(intent: Intent) {
        val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent.action != Intent.ACTION_SEND || reopened) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (!text.isNullOrBlank()) return prompter.receive(text)
        // File managers share a .txt as a file rather than as text.
        val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return
        Thread {
            val body = runCatching {
                contentResolver.openInputStream(file)?.use { input ->
                    val buffer = ByteArray(MAX_BYTES)
                    var n = 0
                    while (n < buffer.size) {
                        val r = input.read(buffer, n, buffer.size - n)
                        if (r < 0) break
                        n += r
                    }
                    String(buffer, 0, n, Charsets.UTF_8).removePrefix("\uFEFF")
                }
            }.getOrNull()
            runOnUiThread {
                if (body.isNullOrBlank()) prompter.message = "That file could not be read as text."
                else prompter.receive(body)
            }
        }.start()
    }

    private companion object { const val MAX_BYTES = 1_000_000 }
}

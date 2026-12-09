package dev.linuxlator

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import dev.linuxlator.ui.AppNavigation
import dev.linuxlator.ui.theme.LinuxlatorTheme

class MainActivity : ComponentActivity() {

    private val pendingContainer = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingContainer.value = intent?.getStringExtra(EXTRA_CONTAINER_ID)
        val graph = (application as LinuxlatorApp).graph
        setContent {
            LinuxlatorTheme {
                AppNavigation(graph, pendingContainer)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingContainer.value = intent.getStringExtra(EXTRA_CONTAINER_ID)
    }

    companion object {
        const val EXTRA_CONTAINER_ID = "container_id"

        fun openIntent(context: Context, containerId: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_CONTAINER_ID, containerId)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}

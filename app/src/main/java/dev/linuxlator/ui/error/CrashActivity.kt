package dev.linuxlator.ui.error

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.linuxlator.core.ShareUtils
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Danger
import dev.linuxlator.ui.theme.LinuxlatorTheme
import dev.linuxlator.ui.theme.TextSecondary
import java.io.File

class CrashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent?.getStringExtra(EXTRA_LOG_PATH)
        setContent {
            LinuxlatorTheme {
                CrashScreen(path, onClose = { finish() })
            }
        }
    }

    companion object {
        const val EXTRA_LOG_PATH = "log_path"
    }
}

@Composable
private fun CrashScreen(path: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val file = remember(path) { path?.let { File(it) } }
    val text = remember(path) {
        file?.takeIf { it.isFile }?.readText()
            ?: "Файл отчёта не найден. Откройте «Настройки → Диагностика», чтобы поделиться app.log."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("💥", style = MaterialTheme.typography.headlineLarge)
        Text("Linuxlator упал", style = MaterialTheme.typography.headlineSmall, color = Danger)
        Text(
            "Отчёт сохранён в files/logs. Приложение можно перезапустить; " +
                "активная Linux-сессия будет остановлена.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = TextSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .background(dev.linuxlator.ui.theme.Surface)
                .padding(12.dp)
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (file != null && file.isFile) {
                        ShareUtils.shareFile(context, file, "Linuxlator crash report")
                    } else {
                        ShareUtils.shareText(context, text, "Linuxlator crash report")
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Поделиться") }
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) {
                Text("Закрыть")
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

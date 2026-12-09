package dev.linuxlator.ui.screens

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.linuxlator.AppGraph
import dev.linuxlator.BuildConfig
import dev.linuxlator.core.ShareUtils
import dev.linuxlator.ui.components.AppHeader
import dev.linuxlator.ui.components.Badge
import dev.linuxlator.ui.components.InfoRow
import dev.linuxlator.ui.components.Panel
import dev.linuxlator.ui.theme.Accent
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Danger
import dev.linuxlator.ui.theme.TextSecondary
import dev.linuxlator.ui.theme.Warning
import dev.linuxlator.ui.vm.SettingsViewModel
import dev.linuxlator.ui.vm.SimpleViewModelFactory

@Composable
fun SettingsScreen(graph: AppGraph, modifier: Modifier = Modifier) {
    val vm: SettingsViewModel = viewModel(factory = SimpleViewModelFactory { SettingsViewModel(graph) })
    val catalogUrl by vm.catalogUrl.collectAsStateWithLifecycle()
    val experimentalGpu by vm.experimentalGpu.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var url by remember(catalogUrl) { mutableStateOf(catalogUrl) }
    var showPhantom by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Background)
    ) {
        AppHeader(title = "Настройки", subtitle = "Linuxlator ${BuildConfig.VERSION_NAME}")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Panel {
                Text("Каталог образов", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "URL JSON-каталога. Пустое поле — использовать встроенный каталог из APK.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        saved = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("https://example.com/catalog.json") }
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (saved) {
                        Text("Сохранено", style = MaterialTheme.typography.bodyMedium, color = Accent)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            vm.saveCatalogUrl(url)
                            saved = true
                        }
                    ) { Text("Сохранить") }
                }
            }

            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Экспериментальный GPU", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Разрешить Turnip / Zink / VirGL в настройках контейнера. " +
                                "В MVP всё равно используется llvmpipe.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = experimentalGpu,
                        onCheckedChange = { vm.setExperimentalGpu(it) }
                    )
                }
            }

            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Phantom process killer", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Android 12+ может завершать дочерние процессы proot. " +
                                "Инструкция по отключению ограничения.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Badge("важно", Warning)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { showPhantom = true }) { Text("Как отключить") }
            }

            Panel {
                Text("Диагностика", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Лог приложения содержит события каталога, загрузки, proot и ошибок. " +
                        "Логи сессии лежат в контейнере и доступны с экрана Linux.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val file = vm.appLogFile()
                        if (file != null) {
                            ShareUtils.shareFile(context, file, "Linuxlator app log")
                        }
                    }
                ) { Text("Поделиться логом приложения") }
            }

            Panel {
                Text("О приложении", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                InfoRow("Версия", BuildConfig.VERSION_NAME)
                InfoRow("Сборка", "targetSdk 28 · minSdk 26")
                InfoRow("Архитектура", "arm64-v8a")
                InfoRow("Лицензия", "GPL-3.0-or-later")
                Spacer(Modifier.height(6.dp))
                Text(
                    "proot — GPL-2.0-or-later (Termux). Компоненты rootfs принадлежат " +
                        "соответствующим дистрибутивам.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            Panel {
                Text("Ограничения MVP", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "• Экран передаётся по VNC из Xvfb; это не нативный XServer.\n" +
                        "• GPU только программный llvmpipe; Mali не ускоряется.\n" +
                        "• RAM/CPU — мягкие ограничения, не изоляция.\n" +
                        "• Звук идёт через FIFO → AudioTrack и может отставать.\n" +
                        "• Один активный контейнер за раз.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            OutlinedButton(
                onClick = { vm.resetOnboarding() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Показать вводный экран при следующем запуске", color = TextSecondary) }

            Text(
                "Сборка APK выполняется в GitHub Actions. Локальная сборка — " +
                    "вспомогательная проверка.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showPhantom) {
        AlertDialog(
            onDismissRequest = { showPhantom = false },
            title = { Text("Phantom process killer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "На Android 12+ система ограничивает число дочерних процессов " +
                            "приложения. proot и XFCE могут быть убиты при сворачивании."
                    )
                    Text(
                        "Способ 1 (ADB, без root):\n" +
                            "adb shell device_config put activity_manager max_phantom_processes 2147483647"
                    )
                    Text(
                        "Способ 2: «Для разработчиков» → отключить ограничение фоновых " +
                            "процессов, если пункт доступен на прошивке."
                    )
                    Text(
                        "Способ 3: держите приложение на экране и отключите оптимизацию " +
                            "батареи для Linuxlator в настройках Android.",
                        color = TextSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPhantom = false }) { Text("Понятно") }
            }
        )
    }
}

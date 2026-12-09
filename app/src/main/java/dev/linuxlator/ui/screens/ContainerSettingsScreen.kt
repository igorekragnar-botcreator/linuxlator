package dev.linuxlator.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.linuxlator.AppGraph
import dev.linuxlator.data.GpuMode
import dev.linuxlator.runtime.ProotRuntime
import dev.linuxlator.ui.Routes
import dev.linuxlator.ui.components.BackHeader
import dev.linuxlator.ui.components.Panel
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Danger
import dev.linuxlator.ui.theme.TextSecondary
import dev.linuxlator.ui.theme.Warning
import dev.linuxlator.ui.vm.ContainerSettingsViewModel
import dev.linuxlator.ui.vm.SimpleViewModelFactory
import kotlin.math.roundToInt

@Composable
fun ContainerSettingsScreen(nav: NavController, graph: AppGraph, containerId: String) {
    val vm: ContainerSettingsViewModel = viewModel(
        key = "settings-$containerId",
        factory = SimpleViewModelFactory { ContainerSettingsViewModel(graph, containerId) }
    )
    val containerValue by vm.container.collectAsStateWithLifecycle()
    val session by graph.runtime.state.collectAsStateWithLifecycle()
    val experimentalGpu by graph.settings.experimentalGpu
        .collectAsStateWithLifecycle(initialValue = false)
    var showDelete by remember { mutableStateOf(false) }

    val container = containerValue
    if (container == null) {
        Box(modifier = Modifier.fillMaxSize().background(Background), contentAlignment = Alignment.Center) {
            Text("Контейнер не найден")
        }
        return
    }

    var name by remember(container.id) { mutableStateOf(container.name) }
    var ram by remember(container.id) { mutableIntStateOf(container.ramMb) }
    var cpu by remember(container.id) { mutableIntStateOf(container.cpuCores) }
    var width by remember(container.id) { mutableIntStateOf(container.width) }
    var height by remember(container.id) { mutableIntStateOf(container.height) }
    var dpi by remember(container.id) { mutableIntStateOf(container.dpi) }
    var gpu by remember(container.id) { mutableStateOf(container.gpu) }
    var audio by remember(container.id) { mutableStateOf(container.audioEnabled) }

    val running = session.containerId == container.id &&
        (session.phase == ProotRuntime.Phase.RUNNING || session.phase == ProotRuntime.Phase.STARTING)
    val resolutions = listOf(1024 to 768, 1280 to 800, 1600 to 900, 1920 to 1080)

    Column(modifier = Modifier.fillMaxSize().background(Background)) {
        BackHeader(
            title = "Настройки",
            subtitle = container.name,
            onBack = { nav.popBackStack() }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (running) {
                Text(
                    "Сессия запущена. Изменения вступят в силу после перезапуска контейнера.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Warning
                )
            }

            Panel {
                Text("Имя", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Panel {
                Text("RAM: $ram МБ", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = ram.toFloat(),
                    onValueChange = { ram = ((it / 256f).roundToInt() * 256).coerceIn(512, 4096) },
                    valueRange = 512f..4096f
                )
                Text(
                    "proot не использует cgroups. Задаётся мягкий потолок виртуальной " +
                        "памяти процесса (ulimit -v) с запасом 2 ГБ; это не лимит всей сессии.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Spacer(Modifier.height(10.dp))
                Text("CPU: $cpu", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = cpu.toFloat(),
                    onValueChange = { cpu = it.toInt().coerceIn(1, 8) },
                    valueRange = 1f..8f,
                    steps = 6
                )
                Text(
                    "Число ядер передаётся окружению как рекомендация. proot без root " +
                        "не может ограничить CPU через cgroups, а системный taskset мы не используем.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            Panel {
                Text("Экран", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Column {
                    resolutions.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (w, h) ->
                                FilterChip(
                                    selected = width == w && height == h,
                                    onClick = {
                                        width = w
                                        height = h
                                    },
                                    label = { Text("${w}×${h}") }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("DPI: $dpi", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = dpi.toFloat(),
                    onValueChange = { dpi = ((it / 24f).roundToInt() * 24).coerceIn(96, 240) },
                    valueRange = 96f..240f
                )
            }

            Panel {
                Text("GPU", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                GpuMode.values.forEach { mode ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = gpu == mode.id,
                            enabled = !mode.experimental || experimentalGpu,
                            onClick = { gpu = mode.id }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.title, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                mode.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
                if (!experimentalGpu) {
                    Text(
                        "Экспериментальные режимы выключены в настройках приложения.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Звук", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "PulseAudio → TCP 4713 → AudioTrack. Возможна задержка.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(checked = audio, onCheckedChange = { audio = it })
                }
            }

            Button(
                onClick = {
                    vm.save(name, ram, cpu, width, height, dpi, gpu, audio)
                    nav.popBackStack()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) { Text("Сохранить") }

            OutlinedButton(
                onClick = { showDelete = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Удалить контейнер", color = Danger) }

            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Удалить контейнер?") },
            text = { Text("Будут удалены rootfs «${container.name}» и логи сессии.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDelete = false
                        vm.delete {
                            nav.navigate(Routes.CONTAINERS) {
                                popUpTo(Routes.CATALOG)
                                launchSingleTop = true
                            }
                        }
                    }
                ) { Text("Удалить", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) { Text("Отмена") }
            }
        )
    }
}

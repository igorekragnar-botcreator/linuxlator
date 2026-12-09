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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.linuxlator.AppGraph
import dev.linuxlator.data.CreateContainerRequest
import dev.linuxlator.data.GpuMode
import dev.linuxlator.download.DownloadState
import dev.linuxlator.runtime.SetupStatus
import dev.linuxlator.ui.Routes
import dev.linuxlator.ui.components.BackHeader
import dev.linuxlator.ui.components.Badge
import dev.linuxlator.ui.components.InfoRow
import dev.linuxlator.ui.components.Panel
import dev.linuxlator.ui.theme.Accent
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Danger
import dev.linuxlator.ui.theme.Success
import dev.linuxlator.ui.theme.TextSecondary
import dev.linuxlator.ui.theme.Warning
import dev.linuxlator.ui.vm.ImageDetailsViewModel
import dev.linuxlator.ui.vm.SimpleViewModelFactory
import kotlin.math.roundToInt

@Composable
fun ImageDetailsScreen(nav: NavController, graph: AppGraph, imageId: String) {
    val vm: ImageDetailsViewModel = viewModel(
        key = "image-$imageId",
        factory = SimpleViewModelFactory { ImageDetailsViewModel(graph, imageId) }
    )
    val image by vm.image.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()
    val experimentalGpu by graph.settings.experimentalGpu
        .collectAsStateWithLifecycle(initialValue = false)

    var showCreate by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
    ) {
        val current = image
        if (current == null) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            return@Box
        }

        val download = downloads[current.id]
        val ready = vm.isReady()
        val downloading = download?.phase == DownloadState.Phase.DOWNLOADING ||
            download?.phase == DownloadState.Phase.VERIFYING
        val setupForImage = setup.imageId == current.id

        Column(modifier = Modifier.fillMaxSize()) {
            BackHeader(
                title = current.name,
                subtitle = current.version,
                onBack = { nav.popBackStack() }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Panel {
                    Row {
                        Text(
                            current.displayName,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        if (ready) Badge("скачано", Success)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        current.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Badge(current.arch, Accent)
                        Badge(current.desktop, TextSecondary)
                        Badge("RAM ${current.minRamMb} МБ+", TextSecondary)
                    }
                }

                Panel {
                    Text("Характеристики", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    InfoRow("Архитектура", current.arch)
                    InfoRow("Формат", current.format)
                    InfoRow("Размер архива", formatSize(current.size))
                    InfoRow(
                        "После установки",
                        if (current.installedSize > 0) "~${formatSize(current.installedSize)}" else "зависит от пакетов"
                    )
                    InfoRow("Минимум RAM", "${current.minRamMb} МБ")
                    InfoRow("Профиль установки", current.installProfile.ifBlank { "—" })
                }

                Panel {
                    Text("Источник", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        current.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("SHA-256", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        current.sha256,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Хеш проверяется автоматически после загрузки. При несовпадении файл удаляется.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }

                if (downloading) {
                    Panel {
                        Text("Загрузка", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { download.fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${formatSize(download.bytes)} из ${formatSize(download.total)} · " +
                                "${(download.fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                if (download?.phase == DownloadState.Phase.ERROR) {
                    Panel {
                        Text("Ошибка загрузки", style = MaterialTheme.typography.titleMedium, color = Danger)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            download.message ?: "Неизвестная ошибка",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Частично скачанный файл сохранён: загрузка продолжится с места остановки.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                if (setupForImage && setup.phase != SetupStatus.Phase.IDLE &&
                    setup.phase != SetupStatus.Phase.DONE
                ) {
                    Panel {
                        Text("Установка контейнера", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        if (setup.progress in 0f..1f && setup.progress > 0f && setup.phase == SetupStatus.Phase.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = { setup.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            setup.message ?: "Подготовка…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (setup.phase == SetupStatus.Phase.ERROR) Danger else TextSecondary
                        )
                        if (setup.phase == SetupStatus.Phase.ERROR) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { vm.resetSetup() }) { Text("Сбросить ошибку") }
                        }
                    }
                }

                if (setupForImage && setup.phase == SetupStatus.Phase.DONE && setup.containerId != null) {
                    Panel {
                        Text("Готово", style = MaterialTheme.typography.titleMedium, color = Success)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Контейнер установлен. Запустите его из раздела «Контейнеры».",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                vm.resetSetup()
                                nav.navigate(Routes.CONTAINERS) { launchSingleTop = true }
                            }
                        ) { Text("К контейнерам") }
                    }
                }

                if (experimentalGpu.not() && ready) {
                    Text(
                        "GPU: доступен только программный llvmpipe. Turnip/VirGL включаются " +
                            "в настройках приложения и не дают гарантий.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Warning
                    )
                }

                Spacer(Modifier.height(4.dp))
                when {
                    ready -> Button(
                        onClick = { showCreate = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) { Text("Создать контейнер") }

                    else -> Button(
                        onClick = { vm.download() },
                        enabled = !downloading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text(
                            when {
                                downloading -> "Загрузка…"
                                download?.phase == DownloadState.Phase.ERROR -> "Повторить загрузку"
                                else -> "Скачать ${formatSize(current.size)}"
                            }
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    val currentImage = image
    if (showCreate && currentImage != null) {
        CreateContainerDialog(
            imageName = currentImage.displayName,
            defaultRam = currentImage.minRamMb.coerceAtLeast(1024),
            experimentalGpu = experimentalGpu,
            onDismiss = { showCreate = false },
            onConfirm = { request ->
                showCreate = false
                vm.install(request)
            }
        )
    }
}

@Composable
private fun CreateContainerDialog(
    imageName: String,
    defaultRam: Int,
    experimentalGpu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CreateContainerRequest) -> Unit
) {
    var name by remember { mutableStateOf(imageName) }
    var ram by remember { mutableIntStateOf(defaultRam.coerceIn(512, 4096)) }
    var cpu by remember { mutableIntStateOf(2) }
    var width by remember { mutableIntStateOf(1280) }
    var height by remember { mutableIntStateOf(800) }
    var dpi by remember { mutableIntStateOf(120) }
    var gpu by remember { mutableStateOf(GpuMode.LLVMPIPE.id) }
    var audio by remember { mutableStateOf(true) }

    val resolutions = listOf(
        1024 to 768,
        1280 to 800,
        1600 to 900,
        1920 to 1080
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый контейнер") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Имя") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("RAM: $ram МБ", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = ram.toFloat(),
                    onValueChange = { ram = ((it / 256f).roundToInt() * 256).coerceIn(512, 4096) },
                    valueRange = 512f..4096f
                )
                Text("Мягкий лимит через ulimit; proot не изолирует память.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)

                Text("CPU: $cpu", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = cpu.toFloat(),
                    onValueChange = { cpu = it.toInt().coerceIn(1, 8) },
                    valueRange = 1f..8f,
                    steps = 6
                )

                Text("Разрешение", style = MaterialTheme.typography.bodyMedium)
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

                Text("DPI: $dpi", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = dpi.toFloat(),
                    onValueChange = { dpi = ((it / 24f).roundToInt() * 24).coerceIn(96, 240) },
                    valueRange = 96f..240f
                )

                Text("GPU", style = MaterialTheme.typography.bodyMedium)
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Звук", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = audio, onCheckedChange = { audio = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        CreateContainerRequest(
                            name = name,
                            ramMb = ram,
                            cpuCores = cpu,
                            width = width,
                            height = height,
                            dpi = dpi,
                            gpu = gpu,
                            audioEnabled = audio
                        )
                    )
                }
            ) { Text("Установить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

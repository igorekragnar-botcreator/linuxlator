package dev.linuxlator.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dev.linuxlator.data.Container
import dev.linuxlator.runtime.ProotRuntime
import dev.linuxlator.runtime.SetupStatus
import dev.linuxlator.ui.Routes
import dev.linuxlator.ui.components.AppHeader
import dev.linuxlator.ui.components.Badge
import dev.linuxlator.ui.components.Panel
import dev.linuxlator.ui.theme.Accent
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Danger
import dev.linuxlator.ui.theme.Success
import dev.linuxlator.ui.theme.TextSecondary
import dev.linuxlator.ui.theme.Warning
import dev.linuxlator.ui.vm.ContainersViewModel
import dev.linuxlator.ui.vm.SimpleViewModelFactory

@Composable
fun ContainersScreen(nav: NavController, graph: AppGraph, modifier: Modifier = Modifier) {
    val vm: ContainersViewModel = viewModel(factory = SimpleViewModelFactory { ContainersViewModel(graph) })
    val containers by vm.containers.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()

    var deleteTarget by remember { mutableStateOf<Container?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Background)
    ) {
        AppHeader(
            title = "Контейнеры",
            subtitle = if (containers.isEmpty()) "Пока пусто" else "${containers.size} шт."
        ) {
            if (session.phase == ProotRuntime.Phase.RUNNING || session.phase == ProotRuntime.Phase.STARTING) {
                TextButton(onClick = { vm.stop() }) { Text("Стоп", color = Danger) }
            }
        }

        if (containers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("📦", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(8.dp))
                    Text("Нет контейнеров", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Скачайте образ в каталоге и создайте первый контейнер.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { nav.navigate(Routes.CATALOG) }) { Text("В каталог") }
                }
            }
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(containers, key = { it.id }) { container ->
                val running = session.containerId == container.id &&
                    (session.phase == ProotRuntime.Phase.RUNNING ||
                        session.phase == ProotRuntime.Phase.STARTING ||
                        session.phase == ProotRuntime.Phase.STOPPING)
                val installed = vm.isProvisioned(container)
                val installingHere = setup.active && setup.containerId == container.id
                // SessionService keeps one session per process; starting a
                // second container would be silently ignored, so block it
                // here with an explicit reason.
                val anotherRunning =
                    session.active && session.containerId != null && session.containerId != container.id

                Panel(
                    modifier = Modifier.clickable {
                        if (!running) nav.navigate(Routes.containerSettings(container.id))
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(container.name, style = MaterialTheme.typography.titleLarge)
                            Text(
                                container.imageName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                        when {
                            running -> Badge("работает", Success)
                            !installed -> Badge("не установлен", Warning)
                            else -> Badge("готов", Accent)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Badge("RAM ${container.ramMb} МБ", TextSecondary)
                        Badge("CPU ${container.cpuCores}", TextSecondary)
                        Badge("${container.width}×${container.height}", TextSecondary)
                        Badge("${container.dpi} DPI", TextSecondary)
                    }

                    if (installingHere) {
                        Spacer(Modifier.height(10.dp))
                        if (setup.progress in 0f..1f && setup.progress > 0f) {
                            LinearProgressIndicator(
                                progress = { setup.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            setup.message ?: "Установка…",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    if (running) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { nav.navigate(Routes.linux(container.id)) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Открыть экран") }
                            OutlinedButton(onClick = { vm.stop() }) { Text("Стоп") }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.start(container.id) },
                                enabled = !setup.active && !anotherRunning,
                                modifier = Modifier.weight(1f)
                            ) { Text(if (installed) "Запустить" else "Установить и запустить") }
                            OutlinedButton(
                                onClick = { nav.navigate(Routes.containerSettings(container.id)) }
                            ) { Text("⚙") }
                            OutlinedButton(onClick = { deleteTarget = container }) {
                                Text("🗑", color = Danger)
                            }
                        }
                        if (anotherRunning) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Сначала остановите другой контейнер: одновременно работает только один.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Warning
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    val target = deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить контейнер?") },
            text = {
                Text(
                    "Контейнер «${target.name}» и весь его rootfs будут удалены. " +
                        "Скачанный архив образа останется в кеше."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.delete(target.id)
                        deleteTarget = null
                    }
                ) { Text("Удалить", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Отмена") }
            }
        )
    }
}

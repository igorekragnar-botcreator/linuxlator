package dev.linuxlator.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.linuxlator.AppGraph
import dev.linuxlator.core.ShareUtils
import dev.linuxlator.runtime.ProotRuntime
import dev.linuxlator.ui.Routes
import dev.linuxlator.ui.components.Badge
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Danger
import dev.linuxlator.ui.theme.Success
import dev.linuxlator.ui.theme.Surface
import dev.linuxlator.ui.theme.TextSecondary
import dev.linuxlator.ui.theme.Warning
import dev.linuxlator.ui.vm.LinuxViewModel
import dev.linuxlator.ui.vm.SimpleViewModelFactory
import dev.linuxlator.vnc.VncKeysyms
import dev.linuxlator.vnc.VncSurfaceView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinuxScreen(nav: NavController, graph: AppGraph, containerId: String) {
    val vm: LinuxViewModel = viewModel(
        key = "linux-$containerId",
        factory = SimpleViewModelFactory { LinuxViewModel(graph, containerId) }
    )
    val session by vm.session.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val vncView = remember { VncSurfaceView(context) }
    var vncState by remember { mutableStateOf(VncSurfaceView.State.CONNECTING) }
    var vncMessage by remember { mutableStateOf<String?>(null) }
    var showLogs by remember { mutableStateOf(false) }
    var showStop by remember { mutableStateOf(false) }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    var shift by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.ensureStarted() }

    DisposableEffect(Unit) {
        vncView.onStateChanged = { state, message ->
            vncState = state
            vncMessage = message
        }
        vncView.start()
        onDispose {
            vncView.onStateChanged = null
            vncView.stop()
        }
    }

    val container = vm.container
    if (container == null) {
        Box(modifier = Modifier.fillMaxSize().background(Background), contentAlignment = Alignment.Center) {
            Text("Контейнер не найден")
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(Background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { nav.popBackStack() }) { Text("‹ Назад") }
            Column(modifier = Modifier.weight(1f)) {
                Text(container.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        vncState == VncSurfaceView.State.CONNECTED -> "VNC подключён · ${vncMessage ?: ""}"
                        session.phase == ProotRuntime.Phase.STARTING -> "Запуск сессии…"
                        else -> vncMessage ?: "Подключение к VNC…"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace
                )
            }
            when (vncState) {
                VncSurfaceView.State.CONNECTED -> Badge("LIVE", Success)
                VncSurfaceView.State.CONNECTING -> Badge("WAIT", Warning)
                VncSurfaceView.State.DISCONNECTED -> Badge("OFF", Danger)
            }
            TextButton(onClick = { showLogs = true }) { Text("Логи") }
            TextButton(onClick = { showStop = true }) { Text("Стоп", color = Danger) }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { vncView },
                modifier = Modifier.fillMaxSize()
            )

            if (vncState != VncSurfaceView.State.CONNECTED) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Background.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(14.dp))
                        Text(
                            session.message ?: setup.message ?: "Запуск Linux…",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            vncMessage ?: "ожидание x11vnc на 127.0.0.1:5900",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace
                        )
                        if (session.phase == ProotRuntime.Phase.ERROR) {
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { vm.ensureStarted() }) { Text("Перезапустить") }
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { showLogs = true }) { Text("Открыть лог") }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = { vncView.showKeyboard() }) { Text("⌨ Клавиатура") }
            FilterChip(
                selected = ctrl,
                onClick = { ctrl = vncView.toggleCtrl() },
                label = { Text("Ctrl") }
            )
            FilterChip(
                selected = alt,
                onClick = { alt = vncView.toggleAlt() },
                label = { Text("Alt") }
            )
            FilterChip(
                selected = shift,
                onClick = { shift = vncView.toggleShift() },
                label = { Text("Shift") }
            )
            TextButton(onClick = { vncView.pressKey(VncKeysyms.ESCAPE) }) { Text("Esc") }
            TextButton(onClick = { vncView.pressKey(VncKeysyms.TAB) }) { Text("Tab") }
            TextButton(onClick = { vncView.pressKey(VncKeysyms.RETURN) }) { Text("Enter") }
            TextButton(onClick = { vncView.sendCtrlAltDel() }) { Text("Ctrl+Alt+Del") }
        }
    }

    if (showLogs) {
        ModalBottomSheet(
            onDismissRequest = { showLogs = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .padding(horizontal = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Лог сессии", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            val file = vm.logFile()
                            ShareUtils.shareFile(context, file, "Linuxlator session log")
                        }
                    ) { Text("Поделиться") }
                }
                if (session.logLines.isEmpty()) {
                    Text(
                        "Пока нет вывода. Если VNC не подключается, проверьте, что " +
                            "первый запуск завершил установку XFCE.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(session.logLines) { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }

    if (showStop) {
        AlertDialog(
            onDismissRequest = { showStop = false },
            title = { Text("Остановить Linux?") },
            text = { Text("proot-процесс и все программы внутри контейнера будут завершены. Файлы сохранятся.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showStop = false
                        vm.stop()
                        nav.navigate(Routes.CONTAINERS) {
                            popUpTo(Routes.CATALOG)
                            launchSingleTop = true
                        }
                    }
                ) { Text("Остановить", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showStop = false }) { Text("Отмена") }
            }
        )
    }
}

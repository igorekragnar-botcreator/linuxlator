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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.linuxlator.AppGraph
import dev.linuxlator.data.ImageSpec
import dev.linuxlator.download.DownloadState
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
import dev.linuxlator.ui.vm.CatalogViewModel
import dev.linuxlator.ui.vm.SimpleViewModelFactory

@Composable
fun CatalogScreen(nav: NavController, graph: AppGraph, modifier: Modifier = Modifier) {
    val vm: CatalogViewModel = viewModel(factory = SimpleViewModelFactory { CatalogViewModel(graph) })
    val catalogState by vm.catalog.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Background)
    ) {
        AppHeader(
            title = "Образы Linux",
            subtitle = "ARM64 · proot · Android 8+"
        ) {
            TextButton(onClick = { vm.refresh() }) { Text("Обновить") }
        }

        if (catalogState.error != null) {
            Text(
                catalogState.error ?: "",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = Warning
            )
        }

        if (catalogState.loading && catalogState.catalog.images.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(catalogState.catalog.images, key = { it.id }) { image ->
                ImageCard(
                    image = image,
                    ready = vm.isReady(image),
                    download = downloads[image.id],
                    onClick = { nav.navigate(Routes.image(image.id)) },
                    onDownload = { vm.download(image) },
                    onOpen = { nav.navigate(Routes.image(image.id)) }
                )
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ImageCard(
    image: ImageSpec,
    ready: Boolean,
    download: DownloadState?,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    onOpen: () -> Unit
) {
    val downloading = download?.phase == DownloadState.Phase.DOWNLOADING ||
        download?.phase == DownloadState.Phase.VERIFYING
    Panel(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    image.displayName,
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    image.notes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            when {                ready -> Badge("скачано", Success)
                download?.phase == DownloadState.Phase.ERROR -> Badge("ошибка", Danger)
                downloading -> Badge("загрузка", Accent)
                else -> Badge(formatSize(image.size), TextSecondary)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Badge(image.arch, Accent)
            Badge(image.desktop, TextSecondary)
            Badge("RAM ${image.minRamMb} МБ+", TextSecondary)
            Badge(image.format, TextSecondary)
        }

        if (downloading) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { download.fraction },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${formatSize(download.bytes)} из ${formatSize(if (download.total > 0) download.total else image.size)} · ${(download.fraction * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = FontFamily.Monospace
            )
        }

        if (download?.phase == DownloadState.Phase.ERROR) {
            Spacer(Modifier.height(8.dp))
            Text(
                download.message ?: "Ошибка загрузки",
                style = MaterialTheme.typography.bodyMedium,
                color = Danger
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${formatSize(image.size)} · ${image.version}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            if (ready) {
                Button(onClick = onOpen) { Text("Открыть") }
            } else {
                Button(onClick = onDownload, enabled = !downloading) {
                    Text(
                        when {
                            downloading -> "Загрузка…"
                            download?.phase == DownloadState.Phase.ERROR -> "Повторить"
                            download != null -> "Продолжить"
                            else -> "Скачать"
                        }
                    )
                }
            }
        }
    }
}

fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) "%.1f ГБ".format(mb / 1024.0) else "%.0f МБ".format(mb)
}

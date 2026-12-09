package dev.linuxlator.ui.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.linuxlator.AppGraph
import dev.linuxlator.data.Container
import dev.linuxlator.data.CreateContainerRequest
import dev.linuxlator.data.ImageSpec
import dev.linuxlator.download.DownloadService
import dev.linuxlator.runtime.SessionService
import dev.linuxlator.runtime.SetupStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SimpleViewModelFactory(private val create: () -> ViewModel) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
}

class CatalogViewModel(private val graph: AppGraph) : ViewModel() {
    val catalog = graph.catalog.state
    val downloads = graph.downloads.states

    init {
        viewModelScope.launch { graph.catalog.refresh() }
    }

    fun refresh() {
        viewModelScope.launch { graph.catalog.refresh() }
    }

    fun download(image: ImageSpec) {
        DownloadService.start(graph.appContext, image.id)
    }

    fun isReady(image: ImageSpec): Boolean = graph.downloads.isReady(image)

    fun image(id: String): ImageSpec? = graph.catalog.find(id)
}

class ImageDetailsViewModel(
    private val graph: AppGraph,
    private val imageId: String
) : ViewModel() {
    private val _image = MutableStateFlow<ImageSpec?>(graph.catalog.find(imageId))
    val image: StateFlow<ImageSpec?> = _image.asStateFlow()

    val downloads = graph.downloads.states
    val setup = SetupStatus.state

    init {
        viewModelScope.launch {
            if (_image.value == null) {
                graph.catalog.refresh()
            }
            _image.value = graph.catalog.find(imageId)
        }
    }

    fun download() {
        val image = _image.value ?: return
        DownloadService.start(graph.appContext, image.id)
    }

    fun isReady(): Boolean = _image.value?.let { graph.downloads.isReady(it) } ?: false

    fun install(request: CreateContainerRequest) {
        val image = _image.value ?: return
        SessionService.install(graph.appContext, image.id, request)
    }

    fun resetSetup() = SetupStatus.reset()
}

class ContainersViewModel(private val graph: AppGraph) : ViewModel() {
    val containers = graph.containers.containers
    val session = graph.runtime.state
    val setup = SetupStatus.state

    fun start(id: String) {
        SessionService.start(graph.appContext, id)
    }

    fun stop() {
        SessionService.stop(graph.appContext)
    }

    fun delete(id: String) {
        viewModelScope.launch {
            if (graph.runtime.runningContainerId() == id) {
                graph.runtime.stop()
            }
            withContext(Dispatchers.IO) { graph.containers.delete(id) }
        }
    }

    fun container(id: String): Container? = graph.containers.get(id)

    fun isProvisioned(container: Container): Boolean =
        container.provisioned || graph.provisioner.isProvisioned(container)
}

class ContainerSettingsViewModel(
    private val graph: AppGraph,
    private val containerId: String
) : ViewModel() {
    private val _container = MutableStateFlow(graph.containers.get(containerId))
    val container: StateFlow<Container?> = _container.asStateFlow()

    fun save(
        name: String,
        ramMb: Int,
        cpuCores: Int,
        width: Int,
        height: Int,
        dpi: Int,
        gpu: String,
        audio: Boolean
    ) {
        val current = _container.value ?: return
        val updated = current.copy(
            name = name.trim().ifEmpty { current.name },
            ramMb = ramMb,
            cpuCores = cpuCores,
            width = width,
            height = height,
            dpi = dpi,
            gpu = gpu,
            audioEnabled = audio
        )
        graph.containers.update(updated)
        _container.value = updated
    }

    fun delete(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            if (graph.runtime.runningContainerId() == containerId) {
                graph.runtime.stop()
            }
            withContext(Dispatchers.IO) { graph.containers.delete(containerId) }
            onDone()
        }
    }
}

class LinuxViewModel(
    private val graph: AppGraph,
    private val containerId: String
) : ViewModel() {
    val container: Container? = graph.containers.get(containerId)
    val session = graph.runtime.state
    val setup = SetupStatus.state

    fun ensureStarted() {
        val running = graph.runtime.runningContainerId()
        if (running == containerId &&
            (graph.runtime.state.value.phase == dev.linuxlator.runtime.ProotRuntime.Phase.RUNNING ||
                graph.runtime.state.value.phase == dev.linuxlator.runtime.ProotRuntime.Phase.STARTING)
        ) {
            return
        }
        if (container != null) {
            SessionService.start(graph.appContext, containerId)
        }
    }

    fun stop() {
        SessionService.stop(graph.appContext)
    }

    fun logFile() = graph.containers.logFile(containerId)
}

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    val catalogUrl = graph.settings.catalogUrl.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ""
    )

    val experimentalGpu = graph.settings.experimentalGpu.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        false
    )

    val onboardingDone = graph.settings.onboardingDone.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        true
    )

    fun saveCatalogUrl(value: String) {
        viewModelScope.launch {
            graph.settings.setCatalogUrl(value)
            graph.catalog.refresh()
        }
    }

    fun setExperimentalGpu(value: Boolean) {
        viewModelScope.launch { graph.settings.setExperimentalGpu(value) }
    }

    fun resetOnboarding() {
        viewModelScope.launch { graph.settings.setOnboardingDone(false) }
    }

    fun appLogFile() = dev.linuxlator.core.AppLog.file()
}

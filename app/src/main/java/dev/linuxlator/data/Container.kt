package dev.linuxlator.data

import kotlinx.serialization.Serializable

@Serializable
data class Container(
    val id: String,
    val name: String,
    val imageId: String,
    val imageName: String,
    val installProfile: String = "",
    val ramMb: Int = 2048,
    val cpuCores: Int = 2,
    val width: Int = 1280,
    val height: Int = 800,
    val dpi: Int = 120,
    val gpu: String = GpuMode.LLVMPIPE.id,
    val audioEnabled: Boolean = true,
    val createdAt: Long = 0L,
    val provisioned: Boolean = false,
    val installedAt: Long = 0L,
    val lastLaunchedAt: Long = 0L
)

data class CreateContainerRequest(
    val name: String,
    val ramMb: Int = 2048,
    val cpuCores: Int = 2,
    val width: Int = 1280,
    val height: Int = 800,
    val dpi: Int = 120,
    val gpu: String = GpuMode.LLVMPIPE.id,
    val audioEnabled: Boolean = true
)

object GpuMode {
    data class Mode(
        val id: String,
        val title: String,
        val description: String,
        val experimental: Boolean
    )

    val LLVMPIPE = Mode(
        id = "llvmpipe",
        title = "llvmpipe (программный)",
        description = "Единственный режим MVP. Работает везде, без аппаратного ускорения.",
        experimental = false
    )

    val TURNIP = Mode(
        id = "turnip",
        title = "Turnip / Zink (экспериментально)",
        description = "В MVP не включён: Xvfb работает через llvmpipe. Настройка сохраняется на будущее.",
        experimental = true
    )

    val VIRGL = Mode(
        id = "virgl",
        title = "VirGL (экспериментально)",
        description = "Не поддерживается в MVP. Изображение всё равно рисуется программно.",
        experimental = true
    )

    val values = listOf(LLVMPIPE, TURNIP, VIRGL)

    fun byId(id: String): Mode = values.firstOrNull { it.id == id } ?: LLVMPIPE
}

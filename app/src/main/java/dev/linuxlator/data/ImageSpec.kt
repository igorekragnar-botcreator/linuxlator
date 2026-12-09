package dev.linuxlator.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ImageSpec(
    val id: String,
    val name: String,
    val version: String,
    val arch: String = "arm64",
    val url: String,
    val sha256: String,
    val size: Long,
    val desktop: String = "XFCE",
    @SerialName("min_ram") val minRamMb: Int = 1024,
    val format: String = "tar.xz",
    @SerialName("install_profile") val installProfile: String = "",
    @SerialName("installed_size") val installedSize: Long = 0L,
    val notes: String = ""
) {
    val displayName: String get() = "$name $version"
}

@Serializable
data class Catalog(
    val schema: Int = 1,
    @SerialName("updated_at") val updatedAt: String = "",
    val images: List<ImageSpec> = emptyList()
)

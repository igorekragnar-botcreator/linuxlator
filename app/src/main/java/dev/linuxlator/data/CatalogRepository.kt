package dev.linuxlator.data

import android.content.Context
import dev.linuxlator.core.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class CatalogState(
    val loading: Boolean = true,
    val catalog: Catalog = Catalog(),
    val error: String? = null
)

class CatalogRepository(
    private val context: Context,
    private val settings: SettingsRepository
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(CatalogState())
    val state: StateFlow<CatalogState> = _state.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _state.update { it.copy(loading = true, error = null) }
        val remoteUrl = settings.catalogUrl.first().trim()
        var loaded: Catalog? = null
        var remoteError: String? = null

        if (remoteUrl.isNotEmpty()) {
            loaded = runCatching { fetch(remoteUrl) }
                .onFailure {
                    remoteError = "Удалённый каталог недоступен: ${it.message}"
                    AppLog.w("Catalog", "remote catalog failed: ${it.message}")
                }
                .getOrNull()
            if (loaded != null) {
                runCatching {
                    File(context.filesDir, CACHE_FILE).writeText(json.encodeToString(Catalog.serializer(), loaded))
                }
            }
        }

        if (loaded == null) {
            loaded = runCatching {
                context.assets.open(ASSET_FILE).bufferedReader().use {
                    json.decodeFromString(Catalog.serializer(), it.readText())
                }
            }.onFailure { AppLog.e("Catalog", "asset catalog failed", it) }
                .getOrNull()
        }

        if (loaded == null) {
            loaded = runCatching {
                val cache = File(context.filesDir, CACHE_FILE)
                json.decodeFromString(Catalog.serializer(), cache.readText())
            }.getOrNull()
        }

        _state.value = if (loaded == null) {
            CatalogState(false, Catalog(), remoteError ?: "Каталог не найден")
        } else {
            CatalogState(false, loaded, remoteError)
        }
        AppLog.i("Catalog", "loaded ${loaded?.images?.size ?: 0} images")
    }

    private fun fetch(url: String): Catalog {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Linuxlator/${dev.linuxlator.BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body ?: error("Пустой ответ")
            return json.decodeFromString(Catalog.serializer(), body.string())
        }
    }

    fun find(id: String): ImageSpec? =
        _state.value.catalog.images.firstOrNull { it.id == id }

    suspend fun findOrLoad(id: String): ImageSpec? {
        if (find(id) == null) refresh()
        return find(id)
    }

    companion object {
        const val ASSET_FILE = "catalog.json"
        const val CACHE_FILE = "catalog-cache.json"
    }
}

package dev.linuxlator.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    val onboardingDone: Flow<Boolean> =
        context.settingsDataStore.data.map { it[ONBOARDING_DONE] ?: false }

    val catalogUrl: Flow<String> =
        context.settingsDataStore.data.map { it[CATALOG_URL].orEmpty() }

    val experimentalGpu: Flow<Boolean> =
        context.settingsDataStore.data.map { it[EXPERIMENTAL_GPU] ?: false }

    val phantomWarningAccepted: Flow<Boolean> =
        context.settingsDataStore.data.map { it[PHANTOM_WARNING] ?: false }

    suspend fun setOnboardingDone(value: Boolean = true) {
        context.settingsDataStore.edit { it[ONBOARDING_DONE] = value }
    }

    suspend fun setCatalogUrl(value: String) {
        context.settingsDataStore.edit { it[CATALOG_URL] = value.trim() }
    }

    suspend fun setExperimentalGpu(value: Boolean) {
        context.settingsDataStore.edit { it[EXPERIMENTAL_GPU] = value }
    }

    suspend fun setPhantomWarningAccepted(value: Boolean) {
        context.settingsDataStore.edit { it[PHANTOM_WARNING] = value }
    }

    suspend fun snapshot(): Map<String, Any> = mapOf(
        "onboardingDone" to (onboardingDone.first()),
        "catalogUrl" to (catalogUrl.first()),
        "experimentalGpu" to (experimentalGpu.first()),
        "phantomWarningAccepted" to (phantomWarningAccepted.first())
    )

    private companion object {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val CATALOG_URL = stringPreferencesKey("catalog_url")
        val EXPERIMENTAL_GPU = booleanPreferencesKey("experimental_gpu")
        val PHANTOM_WARNING = booleanPreferencesKey("phantom_warning_accepted")
    }
}

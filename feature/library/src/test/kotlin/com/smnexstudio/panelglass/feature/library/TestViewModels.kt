package com.smnexstudio.panelglass.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.updateAndGet
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Holds view models built by hand in a store, so a test can clear them (cancelling their scopes) before it closes the
 * database they read: a scope left running would query a closed database and fail a later test.
 */
internal class TestViewModels {
    private val store = ViewModelStore()
    private var n = 0

    fun <T : ViewModel> keep(vm: T): T {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = vm as V
        }
        return ViewModelProvider(store, factory)["vm" + n++, vm.javaClass]
    }

    fun clear() = store.clear()
}

internal fun memoryDataStore(): androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> =
    object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
        private val state = kotlinx.coroutines.flow.MutableStateFlow<androidx.datastore.preferences.core.Preferences>(androidx.datastore.preferences.core.emptyPreferences())
        override val data: kotlinx.coroutines.flow.Flow<androidx.datastore.preferences.core.Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences) =
            state.updateAndGet { transform(it) }
    }

/**
 * A real [GeminiEngine] and key store that never reach the internet: the model listing answers [listing] (the JSON of
 * Gemini's `models` call), or fails like a lost connection when it is null.
 */
internal class FakeGemini(settings: com.smnexstudio.panelglass.core.data.prefs.SettingsRepository) {
    var listing: String? = null
    val keys = com.smnexstudio.panelglass.core.data.secure.SecureKeyStore(
        memoryDataStore(),
        object : com.smnexstudio.panelglass.core.data.secure.BlobCrypto {
            override fun encrypt(plain: String) = plain.reversed()
            override fun decrypt(blob: String) = blob.reversed()
        },
    )
    val engine = com.smnexstudio.panelglass.core.engine.llm.GeminiEngine(
        com.smnexstudio.panelglass.core.engine.http.HttpEngineSupport(
            okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                val body = listing ?: throw java.io.IOException("offline")
                okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }.build(),
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true },
        ),
        keys, settings,
    )
}

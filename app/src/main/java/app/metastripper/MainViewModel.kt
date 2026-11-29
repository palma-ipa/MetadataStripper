package app.metastripper

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.metastripper.data.AppSettings
import app.metastripper.data.CleanResult
import app.metastripper.data.ImageProcessor
import app.metastripper.data.PhotoItem
import app.metastripper.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

enum class Stage { HOME, REVIEW, PROCESSING, DONE }

data class UiState(
    val stage: Stage = Stage.HOME,
    val items: List<PhotoItem> = emptyList(),
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val results: List<CleanResult> = emptyList(),
    val isSaving: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val processor = ImageProcessor(app)
    private val settingsRepository = SettingsRepository(app)
    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val ids = AtomicLong(0)
    private val scanLimit = Semaphore(3)

    var mediaLocationAsked: Boolean
        get() = settingsRepository.mediaLocationAsked
        set(value) {
            settingsRepository.mediaLocationAsked = value
        }

    fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsRepository.update(transform)

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val current = _state.value
        if (current.stage == Stage.PROCESSING) return
        val base = if (current.stage == Stage.DONE) {
            processor.clearCache()
            UiState()
        } else {
            current
        }
        val known = base.items.map { it.uri }.toSet()
        val fresh = uris.distinct()
            .filter { it !in known }
            .take(MAX_ITEMS - base.items.size)
            .map { PhotoItem(id = ids.incrementAndGet(), uri = it) }
        _state.value = base.copy(stage = Stage.REVIEW, items = base.items + fresh)

        fresh.forEach { item ->
            viewModelScope.launch {
                scanLimit.withPermit {
                    val described = withContext(Dispatchers.IO) { processor.describe(item) }
                    _state.update { s -> s.copy(items = s.items.map { if (it.id == described.id) described else it }) }
                }
            }
        }
    }

    fun removeItem(id: Long) {
        _state.update { s ->
            val remaining = s.items.filterNot { it.id == id }
            if (remaining.isEmpty()) UiState() else s.copy(items = remaining)
        }
    }

    fun cleanAll() {
        val snapshot = _state.value
        if (snapshot.stage != Stage.REVIEW || snapshot.items.isEmpty()) return
        val settings = settings.value
        _state.update { it.copy(stage = Stage.PROCESSING, progressDone = 0, progressTotal = snapshot.items.size) }

        viewModelScope.launch {
            val results = mutableListOf<CleanResult>()
            snapshot.items.forEachIndexed { index, original ->
                // Use the scanned version if it finished in the meantime.
                val item = _state.value.items.firstOrNull { it.id == original.id } ?: original
                var result = withContext(Dispatchers.IO) { processor.clean(item, settings) }
                if (settings.autoSave && result.ok) {
                    result = withContext(Dispatchers.IO) { processor.saveToGallery(result) }
                }
                results += result
                _state.update { it.copy(progressDone = index + 1) }
            }
            _state.update { it.copy(stage = Stage.DONE, results = results) }
        }
    }

    fun saveAll() {
        val s = _state.value
        if (s.stage != Stage.DONE || s.isSaving) return
        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                s.results.map { if (it.ok && it.savedUri == null) processor.saveToGallery(it) else it }
            }
            _state.update { it.copy(results = saved, isSaving = false) }
        }
    }

    fun shareIntent(): Intent? = processor.shareIntent(_state.value.results)

    fun startOver() {
        if (_state.value.stage == Stage.PROCESSING) return
        processor.clearCache()
        _state.value = UiState()
    }

    companion object {
        const val MAX_ITEMS = 100
    }
}

package com.mangotini.declutter.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mangotini.declutter.BuildConfig
import com.mangotini.declutter.DeclutterApp
import com.mangotini.declutter.analysis.DuplicateGroup
import com.mangotini.declutter.analysis.MonthRange
import com.mangotini.declutter.analysis.PhotoGrouper
import com.mangotini.declutter.analysis.ReviewCalendar
import com.mangotini.declutter.data.AppSettings
import com.mangotini.declutter.data.Decision
import com.mangotini.declutter.data.MarkEntity
import com.mangotini.declutter.data.PhotoEntity
import com.mangotini.declutter.update.AvailableUpdate
import com.mangotini.declutter.update.CheckOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

enum class PhotoAccess(val storageMode: String) {
    NONE(""),
    PARTIAL("partial"),
    FULL("full"),
}

enum class SectionKind(val title: String) {
    LAST_MONTH("Review last month"),
    DUPLICATES("Duplicates & bursts"),
    BLURRY("Blurry photos"),
    SCREENSHOTS("Screenshots & chat images");

    companion object {
        fun fromRoute(value: String?): SectionKind = entries.firstOrNull { it.name == value } ?: LAST_MONTH
    }
}

data class ScanState(
    val running: Boolean = false,
    val checked: Int = 0,
    val total: Int = 0,
    val error: String? = null,
)

data class DeckRequest(
    val section: SectionKind,
    val groupKey: String? = null,
    val month: String? = null,
    val keeperId: Long? = null,
)

data class DeckUndo(val mediaId: Long, val previous: Decision?)

data class DeckUiState(
    val request: DeckRequest? = null,
    val items: List<PhotoEntity> = emptyList(),
    val index: Int = 0,
    val history: List<DeckUndo> = emptyList(),
) {
    val current: PhotoEntity? get() = items.getOrNull(index)
    val isFinished: Boolean get() = request != null && index >= items.size
}

data class AppUiState(
    val access: PhotoAccess = PhotoAccess.NONE,
    val wasDenied: Boolean = false,
    val photos: List<PhotoEntity> = emptyList(),
    val marks: Map<Long, Decision> = emptyMap(),
    val groups: List<DuplicateGroup> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val scan: ScanState = ScanState(),
    val deck: DeckUiState = DeckUiState(),
    val updateChecking: Boolean = false,
) {
    val resultsReady: Boolean
        get() = access != PhotoAccess.NONE &&
            settings.lastScanCompletedAt > 0L &&
            settings.lastScanMode == access.storageMode

    val markedPhotos: List<PhotoEntity>
        get() = photos.filter { marks[it.mediaId] == Decision.DELETE }.sortedByDescending { it.sizeBytes }

    val markedBytes: Long get() = markedPhotos.sumOf { it.sizeBytes }

    val analyzablePhotos: List<PhotoEntity> get() = photos.filter { it.isAnalyzable }

    fun lastMonth(monthOverride: YearMonth? = null, zone: ZoneId = ZoneId.systemDefault()): List<PhotoEntity> {
        val month = monthOverride ?: ReviewCalendar.previousMonth(ZonedDateTime.now(zone))
        val range: MonthRange = ReviewCalendar.monthRange(month, zone)
        return photos.filter { it.dateTakenMs in range }.sortedByDescending { it.dateTakenMs }
    }

    fun likelyBlurry(): List<PhotoEntity> =
        analyzablePhotos.filter { it.isLikelyBlurry }.sortedBy { it.sharpness ?: 0.0 }

    fun allBySharpnessWorstFirst(): List<PhotoEntity> =
        analyzablePhotos.sortedBy { it.sharpness ?: 0.0 }

    fun screenshotSection(): List<PhotoEntity> =
        photos.filter { it.isScreenshot || it.isChatImage }.sortedByDescending { it.dateTakenMs }

    fun sectionItems(section: SectionKind, month: YearMonth? = null): List<PhotoEntity> = when (section) {
        SectionKind.LAST_MONTH -> lastMonth(month)
        SectionKind.DUPLICATES -> groups.flatMap { it.nonKeepers }.distinctBy { it.mediaId }
        SectionKind.BLURRY -> likelyBlurry()
        SectionKind.SCREENSHOTS -> screenshotSection()
    }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as DeclutterApp).container
    private val photoDao = container.database.photoDao()
    private val markDao = container.database.markDao()

    private val _ui = MutableStateFlow(AppUiState(access = computeAccess()))
    val ui: StateFlow<AppUiState> = _ui.asStateFlow()

    val availableUpdate: StateFlow<AvailableUpdate?> = container.updateCenter.available

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _pendingNavigation = MutableStateFlow<String?>(null)
    val pendingNavigation: StateFlow<String?> = _pendingNavigation.asStateFlow()

    private var scanJob: Job? = null
    private var groupsJob: Job? = null
    private val markMutex = Mutex()

    private fun recomputeGroups(photos: List<PhotoEntity>) {
        groupsJob?.cancel()
        if (photos.size < 2) {
            _ui.update { it.copy(groups = emptyList()) }
            return
        }
        groupsJob = viewModelScope.launch {
            val groups = withContext(Dispatchers.Default) { PhotoGrouper.duplicateGroups(photos) }
            _ui.update { state ->
                // Ignore a group result computed for an older photo list.
                if (state.photos === photos) state.copy(groups = groups) else state
            }
        }
    }

    init {
        viewModelScope.launch {
            container.settings.settings.collect { settings ->
                _ui.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            photoDao.observeAll().collect { photos ->
                _ui.update { it.copy(photos = photos) }
                // While a scan is adding photos in batches, wait for the last batch.
                if (!_ui.value.scan.running) recomputeGroups(photos)
            }
        }
        viewModelScope.launch {
            markDao.observeAll().collect { marks ->
                _ui.update { state ->
                    state.copy(marks = marks.mapNotNull { mark ->
                        Decision.fromStored(mark.decision)?.let { mark.mediaId to it }
                    }.toMap())
                }
            }
        }
        viewModelScope.launch {
            val settings = container.settings.settings.first()
            if (_ui.value.access != PhotoAccess.NONE && settings.lastScanCompletedAt > 0L && scanJob == null) {
                startScan()
            }
        }
    }

    private fun computeAccess(): PhotoAccess {
        val context = getApplication<Application>()
        fun granted(permission: String): Boolean =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when {
                granted(Manifest.permission.READ_MEDIA_IMAGES) -> PhotoAccess.FULL
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoAccess.PARTIAL
                else -> PhotoAccess.NONE
            }
        } else {
            if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) PhotoAccess.FULL else PhotoAccess.NONE
        }
    }

    fun onResume() {
        val fresh = computeAccess()
        val previous = _ui.value.access
        if (fresh == previous) return
        _ui.update { it.copy(access = fresh) }
        if (fresh == PhotoAccess.NONE) {
            scanJob?.cancel()
            _ui.update { it.copy(deck = DeckUiState()) }
        } else if (_ui.value.settings.lastScanCompletedAt > 0L || previous == PhotoAccess.NONE) {
            startScan()
        }
    }

    fun onPermissionResult() {
        val fresh = computeAccess()
        _ui.update { it.copy(access = fresh, wasDenied = fresh == PhotoAccess.NONE) }
        if (fresh != PhotoAccess.NONE) {
            startScan()
        } else {
            _ui.update { it.copy(scan = ScanState()) }
        }
    }

    fun startScan() {
        if (_ui.value.access == PhotoAccess.NONE) return
        if (scanJob?.isActive == true) return
        val mode = _ui.value.access.storageMode
        _ui.update { it.copy(scan = ScanState(running = true), wasDenied = false) }
        scanJob = viewModelScope.launch {
            var failure: String? = null
            try {
                container.scanner.scan { progress ->
                    _ui.update { state ->
                        state.copy(scan = state.scan.copy(running = true, checked = progress.checked, total = progress.total))
                    }
                }
                container.settings.setScanCompleted(mode, System.currentTimeMillis())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failure = "Something went wrong while checking photos. Please try again."
            } finally {
                withContext(NonCancellable) {
                    _ui.update { state ->
                        state.copy(scan = state.scan.copy(running = false, error = failure))
                    }
                    recomputeGroups(_ui.value.photos)
                }
            }
        }
    }

    fun cancelScan() {
        val job = scanJob
        if (job != null && job.isActive) {
            job.cancel()
            _ui.update { it.copy(scan = it.scan.copy(running = false)) }
        }
    }

    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    fun consumeNavigation() {
        _pendingNavigation.value = null
    }

    fun openReminderMonth(month: String?) {
        val safeMonth = month?.takeIf { runCatching { YearMonth.parse(it) }.isSuccess }
            ?: ReviewCalendar.previousMonth(ZonedDateTime.now()).toString()
        openDeck(DeckRequest(SectionKind.LAST_MONTH, month = safeMonth))
        _pendingNavigation.value = "deck"
    }

    fun openDeck(request: DeckRequest) {
        val state = _ui.value
        val items: List<PhotoEntity> = when {
            request.section == SectionKind.DUPLICATES && request.groupKey != null -> {
                val group = state.groups.firstOrNull { it.key == request.groupKey }
                val keeper = request.keeperId ?: group?.keeperId
                group?.photos?.filter { it.mediaId != keeper }?.sortedWith(
                    compareBy<PhotoEntity> { it.sharpness ?: 0.0 }.thenByDescending { it.pixels },
                ).orEmpty()
            }
            request.section == SectionKind.LAST_MONTH -> {
                val month = request.month?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
                state.lastMonth(month)
            }
            else -> state.sectionItems(request.section)
        }
        val firstPending = items.indexOfFirst { state.marks[it.mediaId] == null }
        val start = if (firstPending < 0) items.size else firstPending
        _ui.update {
            it.copy(deck = DeckUiState(request = request, items = items, index = start, history = emptyList()))
        }
    }

    fun closeDeck() {
        _ui.update { it.copy(deck = DeckUiState()) }
    }

    fun chooseInDeck(decision: Decision) {
        val deck = _ui.value.deck
        val current = deck.current ?: return
        val previous = _ui.value.marks[current.mediaId]
        val updated = deck.copy(
            index = deck.index + 1,
            history = (deck.history + DeckUndo(current.mediaId, previous)).takeLast(UNDO_LIMIT),
        )
        _ui.update { it.copy(deck = updated) }
        viewModelScope.launch {
            markMutex.withLock {
                markDao.upsert(MarkEntity(current.mediaId, decision.stored))
            }
        }
    }

    fun undoDeck() {
        val deck = _ui.value.deck
        val last = deck.history.lastOrNull() ?: return
        val previousIndex = deck.items.indexOfFirst { it.mediaId == last.mediaId }
        val newIndex = if (previousIndex >= 0) previousIndex else deck.index
        _ui.update {
            it.copy(deck = deck.copy(index = newIndex, history = deck.history.dropLast(1)))
        }
        viewModelScope.launch {
            markMutex.withLock {
                if (last.previous == null) markDao.clear(last.mediaId) else {
                    markDao.upsert(MarkEntity(last.mediaId, last.previous.stored))
                }
            }
        }
    }

    fun keepKeeperAndMarkRest(groupKey: String, keeperId: Long) {
        val group = _ui.value.groups.firstOrNull { it.key == groupKey } ?: return
        if (group.photos.none { it.mediaId == keeperId }) return
        val rest = group.photos.filter { it.mediaId != keeperId }
        viewModelScope.launch {
            markMutex.withLock {
                markDao.upsert(MarkEntity(keeperId, Decision.KEEP.stored))
                rest.forEach { markDao.upsert(MarkEntity(it.mediaId, Decision.DELETE.stored)) }
            }
            _messages.tryEmit("Marked ${rest.size} ${if (rest.size == 1) "photo" else "photos"} for delete. Kept one.")
        }
    }

    fun onDeleteRequestResult(confirmed: Boolean) {
        if (!confirmed) {
            _messages.tryEmit("Nothing was deleted.")
            return
        }
        _messages.tryEmit("Photos deleted. Checking your library again.")
        startScan()
    }

    fun updateReminder(enabled: Boolean) {
        viewModelScope.launch {
            container.settings.setReminderEnabled(enabled)
            container.reminderScheduler.apply(enabled, _ui.value.settings.reminderDay)
        }
    }

    fun updateReminderDay(day: Int) {
        viewModelScope.launch {
            val safe = day.coerceIn(1, 28)
            container.settings.setReminderDay(safe)
            if (_ui.value.settings.reminderEnabled) container.reminderScheduler.scheduleNext(safe)
        }
    }

    fun checkForUpdatesManually() {
        if (_ui.value.updateChecking) return
        _ui.update { it.copy(updateChecking = true) }
        viewModelScope.launch {
            val outcome = container.updateCenter.checkNow()
            _ui.update { it.copy(updateChecking = false) }
            when (outcome) {
                CheckOutcome.UpToDate -> _messages.tryEmit("You have the newest version.")
                is CheckOutcome.Found -> Unit // The update dialog opens from availableUpdate.
                is CheckOutcome.Failed -> _messages.tryEmit(outcome.message)
            }
        }
    }

    fun dismissUpdate() {
        container.updateCenter.dismiss()
    }

    companion object {
        private const val UNDO_LIMIT = 50
        const val CURRENT_VERSION = BuildConfig.VERSION_NAME
        const val CURRENT_BUILD = BuildConfig.VERSION_CODE
    }
}

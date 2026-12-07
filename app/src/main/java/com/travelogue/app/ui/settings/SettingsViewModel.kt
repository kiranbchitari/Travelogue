package com.travelogue.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.theme.AppTheme
import com.travelogue.app.core.designsystem.theme.ThemeMode
import com.travelogue.app.core.storage.StorageUsage
import com.travelogue.app.data.backup.BackupStatus
import com.travelogue.app.data.backup.backupStatus
import com.travelogue.app.data.settings.AppSettings
import com.travelogue.app.ui.backup.minuteClock
import com.travelogue.app.di.AppContainer
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private val _usage = MutableStateFlow<StorageUsage?>(null)
    val usage: StateFlow<StorageUsage?> = _usage

    val counts: StateFlow<Pair<Int, Int>> = combine(c.trips.observeTrips(), c.photos.observeAll()) { t, p -> t.size to p.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0 to 0)

    val hasDemo: StateFlow<Boolean> = c.trips.observeTrips().map { list -> list.any { it.uuid.startsWith(DEMO_PREFIX) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Backup health plus the current time, for "Last backup 2 hours ago". */
    val backup: StateFlow<Pair<BackupStatus, Long>?> =
        combine(c.settings.backupHistory, c.backup.observeContents(), minuteClock()) { h, n, now -> backupStatus(h, n, now) to now }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val message: SharedFlow<String> = _message

    init {
        refreshUsage()
        // Keep the storage figure current as photos are added/removed.
        viewModelScope.launch { c.photos.observeAll().drop(1).collect { refreshUsage() } }
    }

    fun refreshUsage() = viewModelScope.launch { _usage.value = runCatching { c.media.usage() }.getOrNull() }

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { c.settings.setTheme(mode) }
    fun setAppTheme(theme: AppTheme) = viewModelScope.launch { c.settings.setAppTheme(theme) }
    fun setCurrency(code: String) = viewModelScope.launch { c.settings.setDefaultCurrency(code) }
    fun setWifiOnlyPhotos(on: Boolean) = viewModelScope.launch {
        c.settings.setWifiOnlyPhotos(on)
        // Turning it off may let waiting photos download now.
        if (!on) c.sync.requestSync()
    }
    fun setNotifyTripChanges(on: Boolean) = viewModelScope.launch { c.settings.setNotifyTripChanges(on) }

    fun loadDemo() = viewModelScope.launch {
        _busy.value = "Creating sample trips…"
        runCatching { c.demo.seed() }
            .onSuccess { _message.tryEmit("Sample trips added. Delete them any time from here.") }
            .onFailure { android.util.Log.w("Travelogue", "sample trips", it); _message.tryEmit("Couldn't create sample data: ${it.message}") }
        _busy.value = null
        refreshUsage()
    }

    fun removeDemo() = viewModelScope.launch {
        _busy.value = "Removing sample trips…"
        runCatching { c.demo.remove() }.onSuccess { _message.tryEmit("Sample trips removed.") }
        _busy.value = null
        refreshUsage()
    }

    fun clearAll() = viewModelScope.launch {
        _busy.value = "Deleting everything…"
        runCatching {
            // Signed in, the account is emptied too; just wiping the phone would let sync refill it.
            if (c.accounts.currentUserId != null) {
                c.sharing.deleteEverything()
                c.backup.resetPhone()
                // Still the same signed-in person: don't walk them through profile setup again.
                c.settings.setProfileSetupShown(true)
            } else {
                c.backup.clearAllData()
            }
        }
            .onSuccess { _message.tryEmit("Everything is deleted.") }
            .onFailure {
                android.util.Log.w("Travelogue", "delete everything", it)
                _message.tryEmit("Couldn't delete everything: ${it.message}")
            }
        _busy.value = null
        refreshUsage()
    }

    companion object {
        const val DEMO_PREFIX = "demo-"
    }
}

package com.travelogue.app.data.sync

import android.util.Log
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SyncStatus(
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
    /** Local changes waiting to go up. */
    val pending: Int = 0,
    /** A short, friendly reason the last sync failed; null when it worked. */
    val error: String? = null,
    val errorAt: Long? = null,
    val offline: Boolean = false,
    /** Photos and files still to download from shared trips. */
    val downloadsRemaining: Int = 0,
    /** Downloads are paused until Wi-Fi (Settings → Download photos on Wi-Fi only). */
    val waitingForWifi: Boolean = false,
)

/**
 * Keeps the phone and Supabase in step while someone is signed in: a sync on sign-in and on opening
 * the app, a push a few seconds after any local change, and a pull whenever Supabase Realtime reports
 * a change by anyone on a shared trip.
 */
@OptIn(FlowPreview::class)
class SyncManager(
    private val supabase: SupabaseClient,
    private val engine: SyncEngine,
    private val accounts: AccountRepository,
    private val dao: SyncDao,
    private val network: NetworkMonitor,
    private val scope: CoroutineScope,
) {
    /** Called after a sync that brought in things other people added (for notifications). */
    var onActivity: (suspend (List<TripActivity>) -> Unit)? = null

    /** Called after every successful sync (to look for new invitations). */
    var onSynced: (suspend () -> Unit)? = null

    private val mutex = Mutex()
    // A conflated channel keeps one pending request even before anyone listens (a SharedFlow would drop it).
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = combine(_status, dao.observeDirtyCount(), network.online, engine.downloads) { s, n, online, d ->
        s.copy(pending = n, offline = !online, downloadsRemaining = d.remaining, waitingForWifi = d.waitingForWifi)
    }.stateIn(scope, SharingStarted.Eagerly, SyncStatus())

    private var session: Job? = null
    private var channel: RealtimeChannel? = null

    fun start() {
        scope.launch {
            accounts.account.map { it?.id }.distinctUntilChanged().collect { uid ->
                session?.cancel()
                channel?.let { c -> runCatching { supabase.realtime.removeChannel(c) } }
                channel = null
                if (uid != null) session = scope.launch { runSession(uid) }
            }
        }
    }

    /** Ask for a sync soon; repeated requests collapse into one. */
    fun requestSync() {
        requests.trySend(Unit)
    }

    /** Sync now and wait for it (pull-to-refresh, "Sync now", before inviting someone). */
    suspend fun syncNow(): Result<Unit> {
        val uid = accounts.currentUserId ?: return Result.failure(IllegalStateException("Sign in to sync"))
        return runSync(uid)
    }

    private suspend fun runSession(uid: String) {
        val jobs = listOf(
            scope.launch { requests.receiveAsFlow().debounce(1_500).collect { runSync(uid) } },
            // Local edits: push a few seconds after the number of waiting changes goes up.
            scope.launch {
                dao.observeDirtyCount().scan(0 to 0) { (_, prev), n -> prev to n }
                    .filter { (prev, n) -> n > prev }.debounce(3_000).collect { requestSync() }
            },
            scope.launch { listenForChanges(uid) },
            // Back online: send what waited and catch up.
            scope.launch { network.online.drop(1).filter { it }.collect { requestSync() } },
            // A slow heartbeat retries anything that failed (no network, a refused row).
            scope.launch {
                while (isActive) {
                    delay(5 * 60_000L)
                    requestSync()
                }
            },
        )
        requestSync()
        try {
            awaitCancellation()
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    private suspend fun listenForChanges(uid: String) {
        runCatching {
            val c = supabase.channel("travelogue-$uid")
            channel = c
            c.postgresChangeFlow<PostgresAction>(schema = "public").onEach { requestSync() }.launchIn(scope)
            c.subscribe()
        }.onFailure { Log.w(TAG, "realtime", it) }
    }

    private suspend fun runSync(uid: String): Result<Unit> = mutex.withLock {
        _status.update { it.copy(syncing = true) }
        val result = runCatching { engine.sync(uid) }
        // The caller went away (pull-to-refresh on a screen that closed): not a failed sync. Finish
        // it in the background instead of reporting the cancellation as an error.
        (result.exceptionOrNull() as? CancellationException)?.let {
            _status.update { st -> st.copy(syncing = false) }
            requestSync()
            throw it
        }
        _status.update {
            it.copy(
                syncing = false,
                lastSyncedAt = if (result.isSuccess) System.currentTimeMillis() else it.lastSyncedAt,
                error = result.exceptionOrNull()?.let(::friendly),
                errorAt = if (result.isSuccess) null else System.currentTimeMillis(),
            )
        }
        // Even a partly failed sync may have brought in other people's additions.
        runCatching { engine.takeActivity().takeIf { it.isNotEmpty() }?.let { onActivity?.invoke(it) } }
            .onFailure { Log.w(TAG, "activity", it) }
        result.onSuccess { Log.i(TAG, "synced") }.onFailure { Log.w(TAG, "sync", it) }
        if (result.isSuccess) runCatching { onSynced?.invoke() }.onFailure { Log.w(TAG, "after sync", it) }
        result
    }

    private fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            !network.isOnline() || m.contains("Unable to resolve host", true) || m.contains("timeout", true) ||
                m.contains("Failed to connect", true) -> "No connection. Changes are saved on this phone and will sync later."
            m.contains("JWT", true) || m.contains("401") -> "Your sign-in has expired. Sign in again to keep syncing."
            m.contains("42501") || m.contains("row-level security", true) -> "Some changes were refused by the server. They will be retried."
            else -> "Some changes could not sync yet. They will be retried."
        }
    }

    private suspend fun awaitCancellation(): Nothing = kotlinx.coroutines.awaitCancellation()

    companion object {
        private const val TAG = "TravelogueSync"
    }
}

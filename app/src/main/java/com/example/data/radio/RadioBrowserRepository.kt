package com.example.data.radio

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class RadioSyncState(
    val isSyncing: Boolean = false,
    val statusText: String = "",
    val lastSyncedAt: Long = 0L,
    val totalSynced: Int = 0,
    val errorMessage: String? = null
)

class RadioBrowserRepository(
    context: Context,
    private val dao: RadioStationDao = RadioBrowserDatabase.getDatabase(context).radioStationDao(),
    private val apiClient: RadioBrowserApiClient = RadioBrowserApiClient()
) {
    companion object {
        private const val TAG = "RadioBrowserRepository"
        private const val PREFS_NAME = "radio_browser_prefs"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val KEY_RADIO_AUTOSTART_ENABLED = "radio_autostart_enabled"

        const val AUTOSTART_STATION_NAME = "ROCK ANTENNE Deutschrock"
        const val AUTOSTART_FALLBACK_UUID = "rockantenne-deutschrock-official-fallback"
        const val AUTOSTART_FALLBACK_MP3_URL = "https://stream.rockantenne.de/deutschrock/stream/mp3"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val localStations: Flow<List<RadioStationEntity>> = dao.observeAllStations()
    val localStationCount: Flow<Int> = dao.observeStationCount()

    private val _radioAutostartEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_RADIO_AUTOSTART_ENABLED, true)
    )
    val radioAutostartEnabled: StateFlow<Boolean> = _radioAutostartEnabled.asStateFlow()

    fun setRadioAutostartEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RADIO_AUTOSTART_ENABLED, enabled).apply()
        _radioAutostartEnabled.value = enabled
    }

    private val _syncState = MutableStateFlow(
        RadioSyncState(
            lastSyncedAt = prefs.getLong(KEY_LAST_SYNCED_AT, 0L)
        )
    )
    val syncState: StateFlow<RadioSyncState> = _syncState.asStateFlow()

    private val _onlineSearchResults = MutableStateFlow<List<RadioStationEntity>>(emptyList())
    val onlineSearchResults: StateFlow<List<RadioStationEntity>> = _onlineSearchResults.asStateFlow()

    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()

    private val _onlineSearchError = MutableStateFlow<String?>(null)
    val onlineSearchError: StateFlow<String?> = _onlineSearchError.asStateFlow()

    suspend fun ensureInitialSyncIfEmpty() {
        val count = withContext(Dispatchers.IO) { dao.getStationCount() }
        if (count == 0 && !_syncState.value.isSyncing) {
            syncFromRadioBrowser()
        } else if (count > 0 && _syncState.value.lastSyncedAt == 0L) {
            val dbTimestamp = withContext(Dispatchers.IO) { dao.getLastSyncedAt() ?: 0L }
            _syncState.value = _syncState.value.copy(lastSyncedAt = dbTimestamp, totalSynced = count)
        }
    }

    suspend fun syncFromRadioBrowser(): Result<Int> = withContext(Dispatchers.IO) {
        if (_syncState.value.isSyncing) {
            return@withContext Result.success(_syncState.value.totalSynced)
        }
        _syncState.value = _syncState.value.copy(
            isSyncing = true,
            statusText = "Verbinde mit radio-browser.info…",
            errorMessage = null
        )
        try {
            val existingFavorites = dao.getFavoriteUuids().toHashSet()
            val fetched = apiClient.fetchSyncCatalog { stage ->
                _syncState.value = _syncState.value.copy(statusText = stage)
            }
            val mergedWithFavorites = fetched.map { station ->
                if (station.stationUuid in existingFavorites) {
                    station.copy(isFavorite = true)
                } else {
                    station
                }
            }
            _syncState.value = _syncState.value.copy(
                statusText = "Speichere ${mergedWithFavorites.size} Sender lokal…"
            )
            dao.upsertAll(mergedWithFavorites)
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_LAST_SYNCED_AT, now).apply()
            val totalCount = dao.getStationCount()
            _syncState.value = RadioSyncState(
                isSyncing = false,
                statusText = "Synchronisiert ($totalCount Sender)",
                lastSyncedAt = now,
                totalSynced = totalCount,
                errorMessage = null
            )
            Result.success(totalCount)
        } catch (e: Exception) {
            Log.e(TAG, "Radio-Browser sync failed: ${e.message}", e)
            _syncState.value = _syncState.value.copy(
                isSyncing = false,
                statusText = "",
                errorMessage = e.message ?: "Synchronisierung fehlgeschlagen"
            )
            Result.failure(e)
        }
    }

    suspend fun searchWorldwideOnline(query: String, onlyMp3: Boolean = false) = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) {
            _onlineSearchResults.value = emptyList()
            _onlineSearchError.value = null
            return@withContext
        }
        _isSearchingOnline.value = true
        _onlineSearchError.value = null
        try {
            val favs = dao.getFavoriteUuids().toHashSet()
            val hits = apiClient.searchWorldwide(clean, onlyMp3 = onlyMp3).map { st ->
                if (st.stationUuid in favs) st.copy(isFavorite = true) else st
            }
            _onlineSearchResults.value = hits
        } catch (e: Exception) {
            Log.e(TAG, "Online search failed: ${e.message}", e)
            _onlineSearchError.value = e.message ?: "Online-Suche fehlgeschlagen"
        } finally {
            _isSearchingOnline.value = false
        }
    }

    fun clearOnlineSearch() {
        _onlineSearchResults.value = emptyList()
        _onlineSearchError.value = null
    }

    suspend fun saveStationLocally(station: RadioStationEntity) = withContext(Dispatchers.IO) {
        val existing = dao.getByUuid(station.stationUuid)
        val merged = station.copy(
            isFavorite = existing?.isFavorite ?: station.isFavorite,
            lastSyncedAt = System.currentTimeMillis()
        )
        dao.upsert(merged)
    }

    suspend fun toggleFavorite(station: RadioStationEntity): Boolean = withContext(Dispatchers.IO) {
        val existing = dao.getByUuid(station.stationUuid)
        val newFav = !(existing?.isFavorite ?: station.isFavorite)
        if (existing != null) {
            dao.setFavorite(station.stationUuid, newFav)
        } else {
            dao.upsert(station.copy(isFavorite = newFav, lastSyncedAt = System.currentTimeMillis()))
        }
        _onlineSearchResults.value = _onlineSearchResults.value.map {
            if (it.stationUuid == station.stationUuid) it.copy(isFavorite = newFav) else it
        }
        newFav
    }

    suspend fun toggleFavoriteByStreamId(streamId: String): Boolean? = withContext(Dispatchers.IO) {
        val uuid = RadioStationEntity.extractUuidFromStreamId(streamId) ?: return@withContext null
        val existing = dao.getByUuid(uuid) ?: return@withContext null
        val newFav = !existing.isFavorite
        dao.setFavorite(uuid, newFav)
        _onlineSearchResults.value = _onlineSearchResults.value.map {
            if (it.stationUuid == uuid) it.copy(isFavorite = newFav) else it
        }
        newFav
    }

    suspend fun findStationByStreamId(streamId: String): RadioStationEntity? = withContext(Dispatchers.IO) {
        val uuid = RadioStationEntity.extractUuidFromStreamId(streamId) ?: return@withContext null
        dao.getByUuid(uuid)
            ?: _onlineSearchResults.value.firstOrNull { it.stationUuid == uuid }
    }

    suspend fun resolveAutostartDeutschrockStation(): RadioStationEntity = withContext(Dispatchers.IO) {
        // 1. Blitzschneller lokaler Treffer in radio_browser.db
        val localCandidates = buildList {
            addAll(dao.findByNameLike("%rock%antenne%deutschrock%"))
            if (isEmpty()) {
                addAll(dao.findByNameLike("%deutschrock%"))
            }
        }
        pickBestRockAntenneDeutschrock(localCandidates)?.let { return@withContext it }

        // 2. Kurzer gezielter Online-Lookup bei radio-browser.info (mit Timeout für Sofortstart)
        val onlineCandidates = withTimeoutOrNull(3_500L) {
            runCatching {
                apiClient.searchWorldwide("Rock Antenne Deutschrock", onlyMp3 = false)
            }.getOrNull()
        }.orEmpty()
        pickBestRockAntenneDeutschrock(onlineCandidates)?.let { matched ->
            val existing = dao.getByUuid(matched.stationUuid)
            val saved = matched.copy(
                isDeutschrock = true,
                isFavorite = existing?.isFavorite ?: matched.isFavorite,
                lastSyncedAt = System.currentTimeMillis()
            )
            dao.upsert(saved)
            return@withContext saved
        }

        // 3. Sofortiger Fallback auf den offiziellen ROCK ANTENNE Deutschrock-Stream
        val existingFallback = dao.getByUuid(AUTOSTART_FALLBACK_UUID)
        val fallback = RadioStationEntity(
            stationUuid = AUTOSTART_FALLBACK_UUID,
            name = AUTOSTART_STATION_NAME,
            streamUrl = AUTOSTART_FALLBACK_MP3_URL,
            homepage = "https://www.rockantenne.de",
            favicon = existingFallback?.favicon.orEmpty(),
            country = "Germany",
            countryCode = "DE",
            language = "german",
            tags = "deutschrock,rock,german rock",
            codec = "MP3",
            bitrate = 128,
            votes = maxOf(existingFallback?.votes ?: 0, 1_000),
            clickCount = maxOf(existingFallback?.clickCount ?: 0, 1_000),
            isDeutschrock = true,
            isFavorite = existingFallback?.isFavorite ?: false,
            lastSyncedAt = System.currentTimeMillis()
        )
        dao.upsert(fallback)
        fallback
    }

    private fun pickBestRockAntenneDeutschrock(
        candidates: List<RadioStationEntity>
    ): RadioStationEntity? {
        val matching = candidates.filter { st ->
            val lowerName = st.name.lowercase()
            val lowerUrl = st.streamUrl.lowercase()
            val isRockAntenne = (lowerName.contains("rock") && lowerName.contains("antenne")) ||
                lowerUrl.contains("rockantenne")
            val isDeutschrock = lowerName.contains("deutschrock") ||
                lowerUrl.contains("deutschrock")
            st.streamUrl.isNotBlank() && isRockAntenne && isDeutschrock
        }
        if (matching.isEmpty()) return null
        return matching.sortedWith(
            compareByDescending<RadioStationEntity> { it.isMp3Stream() }
                .thenByDescending { it.streamUrl.startsWith("https://", ignoreCase = true) }
                .thenByDescending { it.bitrate }
                .thenByDescending { it.votes }
        ).first()
    }

    suspend fun reportClickForStream(streamId: String) {
        val uuid = RadioStationEntity.extractUuidFromStreamId(streamId) ?: return
        if (uuid == AUTOSTART_FALLBACK_UUID) return
        apiClient.reportStationClick(uuid)
    }
}

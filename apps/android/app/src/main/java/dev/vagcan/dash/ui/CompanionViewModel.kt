package dev.vagcan.dash.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.vagcan.dash.VagcanApp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.BleTelemetryService
import dev.vagcan.dash.ble.ClientSource
import dev.vagcan.dash.ble.DidKey
import dev.vagcan.dash.ble.SubscriptionDiffEngine
import dev.vagcan.dash.ble.TelemetryState
import dev.vagcan.dash.core.ChannelSummaryData
import dev.vagcan.dash.core.ProfileSummaryData
import dev.vagcan.dash.core.UnitSummaryData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.DashboardPage
import dev.vagcan.dash.data.LoadedProfileEntry
import dev.vagcan.dash.data.QrImportUrl
import dev.vagcan.dash.data.StoredProfileMeta
import dev.vagcan.dash.data.WidgetStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Locale
import java.util.UUID

/**
 * Top-level phone companion navigation tabs.
 */
enum class CompanionTab(val label: String) {
    STATUS("Status"),
    PAGES("Pages"),
    LIVE("Live"),
    FAULTS("Faults"),
}

/**
 * Single immutable UI snapshot driving all 4 companion Compose tabs.
 */
data class CompanionUiState(
    val selectedTab: CompanionTab = CompanionTab.STATUS,
    val telemetry: TelemetryState = TelemetryState(),
    val activeProfile: ProfileSummaryData? = null,
    val activeUnits: List<UnitSummaryData> = emptyList(),
    val profiles: List<StoredProfileMeta> = emptyList(),
    val dashboardConfig: DashboardConfig? = null,
    val catalogChannels: List<ChannelSummaryData> = emptyList(),
    val hasDashSeed: Boolean = false,
    val maxSubscriptions: Int = SubscriptionDiffEngine.DEFAULT_MAX_SUBSCRIPTIONS,
    val importInProgress: Boolean = false,
    val importStatus: String? = null,
    val importError: String? = null,
    val boardPickerOpen: Boolean = false,
    val missingBlePermissions: Boolean = false,
    val previewMode: Boolean = false,
)

private data class ProfileSnapshot(
    val summary: ProfileSummaryData? = null,
    val units: List<UnitSummaryData> = emptyList(),
    val catalogChannels: List<ChannelSummaryData> = emptyList(),
    val hasDashSeed: Boolean = false,
)

private data class LocalUiState(
    val selectedTab: CompanionTab = CompanionTab.STATUS,
    val importInProgress: Boolean = false,
    val importStatus: String? = null,
    val importError: String? = null,
    val boardPickerOpen: Boolean = false,
    val missingBlePermissions: Boolean = false,
    val previewMode: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionViewModel(application: Application) : AndroidViewModel(application) {

    private val app: VagcanApp = VagcanApp.from(application)
    private val maxSubscriptions: Int = try {
        app.mobileCore.guardLimits().maxSubscriptions
    } catch (_: Exception) {
        SubscriptionDiffEngine.DEFAULT_MAX_SUBSCRIPTIONS
    }

    private val localState = MutableStateFlow(
        LocalUiState(missingBlePermissions = !hasRequiredBlePermissions()),
    )

    private val _snackbarEvents = Channel<String>(Channel.BUFFERED)
    val snackbarEvents: Flow<String> = _snackbarEvents.receiveAsFlow()

    private val profileSnapshot: StateFlow<ProfileSnapshot> = app.activeProfile
        .mapLatest { entry -> loadProfileSnapshot(entry) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ProfileSnapshot(),
        )

    val uiState: StateFlow<CompanionUiState> = combine(
        combine(
            app.telemetryStore.state,
            profileSnapshot,
            app.profiles,
            app.dashboardConfig,
            localState,
        ) { telemetry, snapshot, profiles, dashboard, local ->
            CompanionUiState(
                selectedTab = local.selectedTab,
                telemetry = telemetry,
                activeProfile = snapshot.summary,
                activeUnits = snapshot.units,
                profiles = profiles,
                dashboardConfig = dashboard,
                catalogChannels = snapshot.catalogChannels,
                hasDashSeed = snapshot.hasDashSeed,
                maxSubscriptions = maxSubscriptions,
                importInProgress = local.importInProgress,
                importStatus = local.importStatus,
                importError = local.importError,
                boardPickerOpen = local.boardPickerOpen,
                missingBlePermissions = local.missingBlePermissions,
            )
        },
        app.previewMode,
    ) { state, preview ->
        state.copy(previewMode = preview)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CompanionUiState(
            maxSubscriptions = maxSubscriptions,
            missingBlePermissions = !hasRequiredBlePermissions(),
        ),
    )

    fun hasRequiredBlePermissions(): Boolean =
        app.hasBleConnectPermission() && app.hasBleScanPermission()

    fun refreshPermissions() {
        val missing = !hasRequiredBlePermissions()
        localState.update { it.copy(missingBlePermissions = missing) }
        if (!missing && app.telemetryStore.state.value.connectionState == BleConnectionState.PERMISSION_REQUIRED) {
            app.telemetryStore.setConnectionState(BleConnectionState.DISCONNECTED, error = null)
        }
    }

    fun selectTab(tab: CompanionTab) {
        localState.update { it.copy(selectedTab = tab) }
        if (tab == CompanionTab.LIVE && app.hasBleConnectPermission()) {
            acquirePhoneLease()
        }
    }

    fun onForegroundStart() {
        refreshPermissions()
        val tab = localState.value.selectedTab
        if (app.hasBleConnectPermission() && (tab == CompanionTab.LIVE || app.idleLeaseController.isActive())) {
            acquirePhoneLease()
        }
    }

    fun onForegroundStop() {
        if (localState.value.boardPickerOpen) {
            stopBoardScan()
        }
        releasePhoneLease()
    }

    fun postSnackbar(message: String) {
        val clean = sanitizeUserMessage(message)
        if (clean.isNotEmpty()) {
            _snackbarEvents.trySend(clean)
        }
    }

    fun reportImportError(message: String) {
        val clean = sanitizeUserMessage(message)
        if (clean.isNotEmpty()) {
            localState.update { it.copy(importError = clean) }
            _snackbarEvents.trySend(clean)
        }
    }

    fun dismissImportError() {
        localState.update { it.copy(importError = null) }
    }

    fun importFromUrl(rawUrl: String) {
        if (localState.value.importInProgress) return
        val parsed = QrImportUrl.parse(rawUrl).getOrElse { err ->
            val msg = sanitizeUserMessage(err.message ?: "Invalid profile import URL")
            localState.update { it.copy(importError = msg) }
            postSnackbar(msg)
            return
        }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    importInProgress = true,
                    importStatus = "Downloading from ${parsed.host}:${parsed.port}…",
                    importError = null,
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    val downloaded = app.profileImporter.downloadFromLanUrl(parsed.rawUrl)
                        .getOrElse { return@withContext Result.failure(it) }
                    app.profileRepository.importBundle(
                        gzipBytes = downloaded.bytes,
                        expectedSha256 = downloaded.expectedSha256,
                    )
                }
                result.onSuccess { entry ->
                    withContext(Dispatchers.IO) { app.onProfileChanged(entry) }
                    localState.update { it.copy(importError = null) }
                    postSnackbar(
                        "Imported ${entry.meta.vin} (${entry.meta.sourceKind.uppercase(Locale.US)})",
                    )
                }.onFailure { err ->
                    val msg = sanitizeUserMessage(
                        err.message ?: "Failed to import from ${parsed.redactedUrl}",
                    )
                    localState.update { it.copy(importError = msg) }
                    postSnackbar(msg)
                }
            } finally {
                localState.update { it.copy(importInProgress = false, importStatus = null) }
            }
        }
    }

    fun importFromStream(streamProvider: () -> InputStream?) {
        if (localState.value.importInProgress) return
        viewModelScope.launch {
            localState.update {
                it.copy(
                    importInProgress = true,
                    importStatus = "Importing .vagprofile…",
                    importError = null,
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    val stream = streamProvider()
                        ?: return@withContext Result.failure(IllegalStateException("Unable to open selected file"))
                    val bytes = stream.use { input ->
                        app.profileImporter.readFromInputStream(input)
                    }.getOrElse { return@withContext Result.failure(it) }
                    app.profileRepository.importBundle(gzipBytes = bytes, expectedSha256 = null)
                }
                result.onSuccess { entry ->
                    withContext(Dispatchers.IO) { app.onProfileChanged(entry) }
                    localState.update { it.copy(importError = null) }
                    postSnackbar(
                        "Imported ${entry.meta.vin} (${entry.meta.sourceKind.uppercase(Locale.US)})",
                    )
                }.onFailure { err ->
                    val msg = sanitizeUserMessage(err.message ?: "Failed to import .vagprofile file")
                    localState.update { it.copy(importError = msg) }
                    postSnackbar(msg)
                }
            } finally {
                localState.update { it.copy(importInProgress = false, importStatus = null) }
            }
        }
    }

    fun selectProfile(vin: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.profileRepository.selectActive(vin)
            }
            result.onSuccess { entry ->
                withContext(Dispatchers.IO) { app.onProfileChanged(entry) }
                postSnackbar("Active profile: ${entry.meta.vin}")
            }.onFailure { err ->
                postSnackbar(sanitizeUserMessage(err.message ?: "Failed to switch profile"))
            }
        }
    }

    fun deleteProfile(vin: String) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                app.profileRepository.deleteProfile(vin).getOrElse { return@withContext Result.failure(it) }
                app.dashboardConfigRepository.deleteForVin(vin)
                val nextActive = app.profileRepository.loadActive().getOrNull()
                app.onProfileChanged(nextActive)
                Result.success(Unit)
            }
            outcome.onSuccess {
                postSnackbar("Deleted profile $vin")
            }.onFailure { err ->
                postSnackbar(sanitizeUserMessage(err.message ?: "Failed to delete profile"))
            }
        }
    }

    fun selectPage(pageId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            app.selectActivePage(pageId)
        }
    }

    fun createPage(rawTitle: String) {
        val title = rawTitle.trim()
        if (title.isEmpty()) {
            postSnackbar("Enter a page name")
            return
        }
        mutateDashboardConfig { current ->
            val newPage = DashboardPage(
                id = "page-${UUID.randomUUID().toString().take(8)}",
                title = title,
                showVoltsStrip = true,
                slots = emptyList(),
            )
            current.copy(
                pages = current.pages + newPage,
                activePageId = newPage.id,
            )
        }
    }

    fun renamePage(pageId: String, rawTitle: String) {
        val title = rawTitle.trim()
        if (title.isEmpty()) {
            postSnackbar("Enter a page name")
            return
        }
        mutateDashboardConfig { current ->
            current.copy(
                pages = current.pages.map { page ->
                    if (page.id == pageId) page.copy(title = title) else page
                },
            )
        }
    }

    fun deletePage(pageId: String) {
        val current = app.dashboardConfig.value ?: return
        if (current.pages.size <= 1) {
            postSnackbar("At least one page must remain")
            return
        }
        mutateDashboardConfig { config ->
            val remaining = config.pages.filterNot { it.id == pageId }
            val nextActive = if (config.activePageId == pageId) {
                remaining.firstOrNull()?.id
            } else {
                config.activePageId
            }
            config.copy(pages = remaining, activePageId = nextActive)
        }
    }

    fun resetPagesFromProfile() {
        val handle = app.activeProfileHandle() ?: return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val seeded = app.dashboardConfigRepository.resetToSeed(handle)
                    .getOrElse { return@withContext Result.failure(it) }
                app.updateDashboardConfig(seeded)
            }
            res.onSuccess {
                postSnackbar("Pages reset from imported profile")
            }.onFailure { err ->
                postSnackbar(sanitizeUserMessage(err.message ?: "Failed to reset pages"))
            }
        }
    }

    fun addChannelSlot(pageId: String, channel: ChannelSummaryData) {
        val current = app.dashboardConfig.value ?: return
        val page = current.pages.firstOrNull { it.id == pageId } ?: return
        val distinctDids = page.slots
            .map { DidKey(it.requestId, it.responseId, it.did) }
            .toMutableSet()
        val candidateKey = DidKey(channel.requestId, channel.responseId, channel.did)
        if (candidateKey !in distinctDids && distinctDids.size >= maxSubscriptions) {
            postSnackbar("Page reached the $maxSubscriptions DID subscription limit")
            return
        }

        val newSlot = ChannelSlot(
            id = "slot-${UUID.randomUUID().toString().take(8)}",
            requestId = channel.requestId,
            responseId = channel.responseId,
            did = channel.did,
            bitOffset = channel.bitOffset,
            bitLength = channel.bitLength,
            label = channel.name,
            unitText = channel.unitText,
            decimals = 1,
            cadenceHz = ChannelSlot.DEFAULT_CADENCE_HZ,
            widgetStyle = WidgetStyle.NUMERIC,
        )
        mutateDashboardConfig { config ->
            config.copy(
                pages = config.pages.map { p ->
                    if (p.id == pageId) p.copy(slots = p.slots + newSlot) else p
                },
            )
        }
    }

    fun removeChannelSlot(pageId: String, slotId: String) {
        mutateDashboardConfig { config ->
            config.copy(
                pages = config.pages.map { p ->
                    if (p.id == pageId) p.copy(slots = p.slots.filterNot { it.id == slotId }) else p
                },
            )
        }
    }

    fun moveChannelSlot(pageId: String, slotId: String, delta: Int) {
        if (delta == 0) return
        mutateDashboardConfig { config ->
            config.copy(
                pages = config.pages.map { p ->
                    if (p.id != pageId) return@map p
                    val idx = p.slots.indexOfFirst { it.id == slotId }
                    val target = idx + delta
                    if (idx < 0 || target !in p.slots.indices) return@map p
                    val reordered = p.slots.toMutableList()
                    val moved = reordered.removeAt(idx)
                    reordered.add(target, moved)
                    p.copy(slots = reordered)
                },
            )
        }
    }

    fun updateChannelSlot(
        pageId: String,
        slotId: String,
        cadenceHz: Int? = null,
        widgetStyle: WidgetStyle? = null,
        label: String? = null,
    ) {
        val validCadence = cadenceHz?.takeIf { it in ChannelSlot.ALLOWED_CADENCES_HZ }
        val cleanLabel = label?.trim()?.takeIf { it.isNotEmpty() }
        mutateDashboardConfig { config ->
            config.copy(
                pages = config.pages.map { p ->
                    if (p.id != pageId) return@map p
                    p.copy(
                        slots = p.slots.map { slot ->
                            if (slot.id != slotId) {
                                slot
                            } else {
                                slot.copy(
                                    cadenceHz = validCadence ?: slot.cadenceHz,
                                    widgetStyle = widgetStyle ?: slot.widgetStyle,
                                    label = cleanLabel ?: slot.label,
                                )
                            }
                        },
                    )
                },
            )
        }
    }

    fun connect(boardAddress: String? = null, boardName: String? = null) {
        refreshPermissions()
        if (!app.hasBleConnectPermission()) {
            postSnackbar("Grant Nearby devices (Bluetooth) permission first")
            return
        }
        acquirePhoneLease()
        if (!boardAddress.isNullOrBlank()) {
            app.startBleAction(BleTelemetryService.ACTION_SELECT_BOARD) {
                putExtra(BleTelemetryService.EXTRA_BOARD_ADDRESS, boardAddress)
                if (!boardName.isNullOrBlank()) {
                    putExtra(BleTelemetryService.EXTRA_BOARD_NAME, boardName)
                }
            }
        } else {
            app.startBleAction(BleTelemetryService.ACTION_CONNECT)
        }
    }

    fun disconnectNow() {
        app.idleLeaseController.forceDisconnectNow()
    }

    fun setPreviewMode(enabled: Boolean) {
        app.setPreviewMode(enabled)
    }

    fun openBoardPicker() {
        refreshPermissions()
        localState.update { it.copy(boardPickerOpen = true) }
        if (hasRequiredBlePermissions()) {
            startBoardScan()
        }
    }

    fun closeBoardPicker() {
        localState.update { it.copy(boardPickerOpen = false) }
        stopBoardScan()
    }

    fun startBoardScan() {
        refreshPermissions()
        if (!hasRequiredBlePermissions()) {
            postSnackbar("Grant Bluetooth permissions to scan for boards")
            return
        }
        app.startBleAction(BleTelemetryService.ACTION_START_SCAN)
    }

    fun stopBoardScan() {
        app.startBleAction(BleTelemetryService.ACTION_STOP_SCAN)
    }

    fun selectBoard(address: String, name: String?) {
        localState.update { it.copy(boardPickerOpen = false) }
        connect(boardAddress = address, boardName = name)
    }

    fun acquirePhoneLease() {
        app.idleLeaseController.acquire(ClientSource.PHONE_UI)
    }

    fun releasePhoneLease() {
        app.idleLeaseController.release(ClientSource.PHONE_UI)
    }

    /**
     * Triggers a strictly read-only sequential UDS `0x19 0x02` DTC scan (`0x08` Stored or `0xFF` All).
     */
    fun scanFaults(includeAllStatus: Boolean) {
        if (app.telemetryStore.state.value.connectionState != BleConnectionState.CONNECTED) {
            postSnackbar("Connect to vagcan-dash before scanning faults")
            return
        }
        if (app.activeProfileHandle() == null) {
            postSnackbar("Import a car profile before scanning faults")
            return
        }
        app.startBleAction(BleTelemetryService.ACTION_SCAN_FAULTS) {
            putExtra(BleTelemetryService.EXTRA_INCLUDE_ALL_STATUS, includeAllStatus)
        }
    }

    private fun mutateDashboardConfig(transform: (DashboardConfig) -> DashboardConfig) {
        val current = app.dashboardConfig.value ?: return
        val updated = transform(current)
        if (updated == current) return
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                app.updateDashboardConfig(updated)
            }
            saved.onFailure { err ->
                postSnackbar(sanitizeUserMessage(err.message ?: "Failed to save dashboard config"))
            }
        }
    }

    private suspend fun loadProfileSnapshot(entry: LoadedProfileEntry?): ProfileSnapshot {
        if (entry == null) return ProfileSnapshot()
        return withContext(Dispatchers.IO) {
            try {
                val handle = entry.handle
                ProfileSnapshot(
                    summary = handle.summary(),
                    units = handle.units(),
                    catalogChannels = handle.allChannels(),
                    hasDashSeed = handle.dashSeed() != null,
                )
            } catch (_: Exception) {
                ProfileSnapshot()
            }
        }
    }

    companion object {
        private val TOKEN_QUERY_REGEX = Regex("""([?&])t=[^&\s]+""", RegexOption.IGNORE_CASE)
        private val SHA_QUERY_REGEX = Regex("""([?&])sha256=[^&\s]+""", RegexOption.IGNORE_CASE)

        /**
         * Strips transfer query parameters (`?t=` / `&t=`) before displaying any message in UI.
         */
        fun sanitizeUserMessage(raw: String): String {
            return raw
                .replace(TOKEN_QUERY_REGEX, "$1t=<redacted>")
                .replace(SHA_QUERY_REGEX, "$1sha256=<redacted>")
                .trim()
        }
    }
}

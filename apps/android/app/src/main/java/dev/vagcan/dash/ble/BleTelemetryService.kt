package dev.vagcan.dash.ble

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.ParcelUuid
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.vagcan.dash.MainActivity
import dev.vagcan.dash.R
import dev.vagcan.dash.VagcanApp
import dev.vagcan.dash.core.LinkOutcomeData
import dev.vagcan.dash.core.LinkPieceData
import dev.vagcan.dash.core.LinkReassemblerHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Non-exported `connectedDevice` [Service] owning the single ESP32-C3 BLE Nordic UART Service
 * (NUS) connection, serialized GATT queue, Rust [LinkReassemblerHandle], dynamic quiet-OLED
 * subscriptions via [SubscriptionDiffEngine], and sequential read-only UDS `0x19 0x02` DTC scans.
 */
class BleTelemetryService : Service() {

    inner class LocalBinder : Binder() {
        fun service(): BleTelemetryService = this@BleTelemetryService
    }

    private enum class PendingGattOp {
        DISCOVER_SERVICES,
        REQUEST_MTU,
        WRITE_DESCRIPTOR,
        WRITE_CHARACTERISTIC,
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var app: VagcanApp
    private lateinit var telemetryStore: TelemetryStore
    private lateinit var prefs: SharedPreferences
    private lateinit var reassembler: LinkReassemblerHandle
    private lateinit var subscriptionDiffEngine: SubscriptionDiffEngine

    private val gattQueue = GattOperationQueue(BleConstants.GATT_OP_TIMEOUT_MS)
    private val rxNotificationChannel = Channel<ByteArray>(Channel.UNLIMITED)
    private val subscriptionLock = Any()
    private val subscriptionMutex = Mutex()
    private val faultScanMutex = Mutex()

    private val pendingAnswers = ConcurrentHashMap<Int, CompletableDeferred<LinkOutcomeData>>()
    private val nextRequestSeq = AtomicInteger(1)

    @Volatile
    private var activeGatt: BluetoothGatt? = null

    @Volatile
    private var rxCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var txCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var activeGattOp: PendingGattOp? = null

    @Volatile
    private var negotiatedMtu: Int = BleConstants.MIN_ATT_MTU

    @Volatile
    private var writeChunkSize: Int = 20

    @Volatile
    private var isHandshakeComplete: Boolean = false

    @Volatile
    private var intentionalDisconnect: Boolean = false

    @Volatile
    private var isForegrounded: Boolean = false

    @Volatile
    private var connectDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var helloDeferred: CompletableDeferred<LinkPieceData.HelloReply>? = null

    private var activeScanCallback: ScanCallback? = null
    private var activeScanJob: Job? = null
    private var connectJob: Job? = null
    private var reconnectJob: Job? = null
    private var faultScanJob: Job? = null
    private var reconnectBackoffMs: Long = BleConstants.RECONNECT_INITIAL_MS

    override fun onCreate() {
        super.onCreate()
        isRunning.set(true)
        app = VagcanApp.from(this)
        telemetryStore = app.telemetryStore
        prefs = getSharedPreferences(BleConstants.BLE_PREFS_NAME, MODE_PRIVATE)
        reassembler = app.mobileCore.newReassembler()
        val limits = app.mobileCore.guardLimits()
        subscriptionDiffEngine = SubscriptionDiffEngine(
            maxSubscriptions = limits.maxSubscriptions,
            minPeriodMs = limits.minPeriodMs,
            maxTimingSubscriptions = limits.maxTimingSubscriptions,
        )

        ensureNotificationChannel()
        restoreSavedBoardToStore()
        startRxConsumerLoop()
        startNotificationUpdaterLoop()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY

        when (action) {
            ACTION_DISCONNECT -> {
                serviceScope.launch { disconnectAndStop() }
                return START_NOT_STICKY
            }

            ACTION_STOP_SCAN -> {
                stopBleScan()
                return START_NOT_STICKY
            }

            ACTION_APPLY_SUBSCRIPTIONS -> {
                serviceScope.launch { applyActiveSubscriptions() }
                return START_NOT_STICKY
            }
        }

        if (!ensureForegroundOrAbort()) {
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_CONNECT -> requestConnect()
            ACTION_START_SCAN -> startManualDiscoveryScan()
            ACTION_SELECT_BOARD -> {
                val address = intent.getStringExtra(EXTRA_BOARD_ADDRESS)?.trim().orEmpty()
                val name = intent.getStringExtra(EXTRA_BOARD_NAME)?.trim()?.ifEmpty { null }
                if (address.isNotEmpty()) {
                    persistSavedBoard(address, name)
                    stopBleScan()
                    requestConnectToAddress(address, name)
                }
            }

            ACTION_SCAN_FAULTS -> {
                val includeAll = intent.getBooleanExtra(EXTRA_INCLUDE_ALL_STATUS, false)
                triggerFaultScan(includeAll)
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning.set(false)
        intentionalDisconnect = true
        stopBleScan()
        connectJob?.cancel()
        reconnectJob?.cancel()
        faultScanJob?.cancel()
        closeGattSilently()
        rxNotificationChannel.close()
        serviceScope.cancel()
        try {
            reassembler.close()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    /**
     * Entry point for bound clients (such as [dev.vagcan.dash.car.VagcanCarSession]) to initiate a
     * connection even if background `startForegroundService` was restricted by Android 14–17.
     */
    fun requestConnectFromBoundClient() {
        if (!app.hasBleConnectPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth permission required to connect",
            )
            return
        }
        if (!isForegrounded) {
            tryPromoteToForegroundSilently()
        }
        requestConnect()
    }

    fun triggerApplySubscriptions() {
        serviceScope.launch { applyActiveSubscriptions() }
    }

    /**
     * Triggers a strictly read-only UDS `0x19 0x02` fault scan over the local binder so bound
     * clients (such as Android Auto) never hit Android 14–17 background FGS start restrictions.
     */
    fun triggerFaultScanFromBoundClient(includeAllStatus: Boolean = false) {
        if (!app.hasBleConnectPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth permission required to scan faults",
            )
            return
        }
        if (!isForegrounded) {
            tryPromoteToForegroundSilently()
        }
        triggerFaultScan(includeAllStatus)
    }

    private fun ensureForegroundOrAbort(): Boolean {
        if (!app.hasBleConnectPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Grant Nearby devices (Bluetooth) permission to connect",
            )
            stopSelf()
            return false
        }
        return try {
            promoteToForeground()
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "connectedDevice foreground service denied by permission", e)
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth permission denied for foreground service",
            )
            stopSelf()
            false
        } catch (e: Exception) {
            val isStartRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            Log.w(TAG, "Foreground service start failed (restricted=$isStartRestricted)", e)
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = if (isStartRestricted) {
                    "Foreground BLE service blocked in background — open vagcan to connect"
                } else {
                    "Unable to start BLE foreground service: ${e.message}"
                },
            )
            stopSelf()
            false
        }
    }

    private fun tryPromoteToForegroundSilently() {
        if (!app.hasBleConnectPermission()) return
        try {
            promoteToForeground()
        } catch (e: Exception) {
            Log.w(TAG, "Bound foreground promotion skipped: ${e.javaClass.simpleName}")
        }
    }

    private fun promoteToForeground() {
        val notification = buildNotification(telemetryStore.state.value)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notification, fgsType)
        isForegrounded = true
    }

    private fun requestConnect() {
        intentionalDisconnect = false
        reconnectJob?.cancel()
        if (isHandshakeComplete && activeGatt != null) {
            serviceScope.launch { applyActiveSubscriptions() }
            return
        }
        if (connectJob?.isActive == true) {
            return
        }

        val savedAddress = prefs.getString(KEY_BOARD_ADDRESS, null)
        val savedName = prefs.getString(KEY_BOARD_NAME, null)
        connectJob = serviceScope.launch {
            if (!savedAddress.isNullOrBlank()) {
                val directOk = connectToSavedOrFallback(savedAddress, savedName)
                if (directOk) return@launch
            }
            scanAndConnectFirstBoard()
        }
    }

    private fun requestConnectToAddress(address: String, name: String?) {
        intentionalDisconnect = false
        reconnectJob?.cancel()
        connectJob?.cancel()
        connectJob = serviceScope.launch {
            if (activeGatt != null) {
                teardownActiveGatt(sendUnsubscribe = true)
            }
            val adapter = bluetoothAdapter()
            if (adapter == null || !adapter.isEnabled) {
                telemetryStore.setConnectionState(
                    BleConnectionState.ERROR,
                    error = "Bluetooth adapter is disabled",
                )
                return@launch
            }
            val device = try {
                adapter.getRemoteDevice(address)
            } catch (e: IllegalArgumentException) {
                telemetryStore.setConnectionState(
                    BleConnectionState.ERROR,
                    error = "Invalid Bluetooth address: $address",
                )
                return@launch
            }
            val ok = connectAndInitializeDevice(device, name ?: safeDeviceName(device))
            if (!ok && !intentionalDisconnect && app.idleLeaseController.isActive()) {
                scheduleReconnect()
            }
        }
    }

    private suspend fun connectToSavedOrFallback(address: String, name: String?): Boolean {
        val adapter = bluetoothAdapter() ?: return false
        if (!adapter.isEnabled) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = "Bluetooth is turned off",
            )
            return false
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return connectAndInitializeDevice(device, name ?: safeDeviceName(device))
    }

    private suspend fun scanAndConnectFirstBoard() {
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = "Bluetooth is unavailable or disabled",
            )
            return
        }
        if (!app.hasBleScanPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Grant Bluetooth scan permission to find vagcan-dash",
            )
            return
        }

        telemetryStore.clearDiscoveredBoards()
        telemetryStore.setConnectionState(BleConnectionState.SCANNING, error = null)

        val discovered = CompletableDeferred<BluetoothDevice>()
        val started = startDualFilterScan(
            onFound = { result ->
                recordScanResult(result)
                if (!discovered.isCompleted) {
                    discovered.complete(result.device)
                }
            },
            onFailed = { errorCode ->
                if (!discovered.isCompleted) {
                    discovered.completeExceptionally(
                        IllegalStateException("BLE scan failed (code=$errorCode)"),
                    )
                }
            },
        )
        if (!started) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = "Unable to start BLE scanner",
            )
            return
        }

        val target = try {
            withTimeoutOrNull(AUTO_CONNECT_SCAN_TIMEOUT_MS) { discovered.await() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = e.message ?: "BLE scan failed",
            )
            null
        } finally {
            stopBleScan()
        }

        if (target == null) {
            if (!intentionalDisconnect && app.idleLeaseController.isActive()) {
                telemetryStore.setConnectionState(
                    BleConnectionState.RECONNECTING,
                    error = "No ${BleConstants.BOARD_NAME} board found nearby",
                )
                scheduleReconnect()
            } else {
                telemetryStore.setConnectionState(BleConnectionState.DISCONNECTED)
            }
            return
        }

        val name = safeDeviceName(target) ?: BleConstants.BOARD_NAME
        persistSavedBoard(target.address, name)
        val ok = connectAndInitializeDevice(target, name)
        if (!ok && !intentionalDisconnect && app.idleLeaseController.isActive()) {
            scheduleReconnect()
        }
    }

    private fun startManualDiscoveryScan() {
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = "Enable Bluetooth to scan for boards",
            )
            return
        }
        if (!app.hasBleScanPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Grant Bluetooth scan permission to discover boards",
            )
            return
        }

        stopBleScan()
        telemetryStore.clearDiscoveredBoards()
        if (!isHandshakeComplete) {
            telemetryStore.setConnectionState(BleConnectionState.SCANNING, error = null)
        }

        val started = startDualFilterScan(
            onFound = { result -> recordScanResult(result) },
            onFailed = { errorCode ->
                telemetryStore.setConnectionState(
                    if (isHandshakeComplete) BleConnectionState.CONNECTED else BleConnectionState.ERROR,
                    error = "BLE scan failed (code=$errorCode)",
                )
            },
        )
        if (!started) return

        activeScanJob = serviceScope.launch {
            delay(MANUAL_SCAN_DURATION_MS)
            stopBleScan()
            if (!isHandshakeComplete && telemetryStore.state.value.connectionState == BleConnectionState.SCANNING) {
                telemetryStore.setConnectionState(BleConnectionState.DISCONNECTED)
            }
        }
    }

    /**
     * Registers TWO OR'd Android [ScanFilter]s matching either `NUS_SERVICE` UUID OR device name
     * `"vagcan-dash"` (mirroring `vag-dash-ble` so ESP32-C3 scan-response drops never miss the board).
     */
    @SuppressLint("MissingPermission")
    private fun startDualFilterScan(
        onFound: (ScanResult) -> Unit,
        onFailed: (Int) -> Unit,
    ): Boolean {
        if (!app.hasBleScanPermission()) return false
        val scanner: BluetoothLeScanner = bluetoothAdapter()?.bluetoothLeScanner ?: return false

        val filters = listOf(
            ScanFilter.Builder()
                .setServiceUuid(ParcelUuid(BleConstants.NUS_SERVICE))
                .build(),
            ScanFilter.Builder()
                .setDeviceName(BleConstants.BOARD_NAME)
                .build(),
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                onFound(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                for (result in results) {
                    onFound(result)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                onFailed(errorCode)
            }
        }

        return try {
            scanner.startScan(filters, settings, callback)
            activeScanCallback = callback
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startScan SecurityException", e)
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth scan permission denied",
            )
            false
        } catch (e: Exception) {
            Log.w(TAG, "startScan failed", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScan() {
        activeScanJob?.cancel()
        activeScanJob = null
        val callback = activeScanCallback ?: return
        activeScanCallback = null
        if (!app.hasBleScanPermission()) return
        try {
            bluetoothAdapter()?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: Exception) {
        }
    }

    private fun recordScanResult(result: ScanResult) {
        val device = result.device ?: return
        val name = result.scanRecord?.deviceName ?: safeDeviceName(device)
        telemetryStore.recordDiscoveredBoard(
            DiscoveredBoard(
                name = name,
                address = device.address,
                rssi = result.rssi,
                lastSeenMs = System.currentTimeMillis(),
            ),
        )
    }

    /**
     * Executes the strictly serialized Pixel 9 BLE NUS initialization sequence:
     * `connectGatt(TRANSPORT_LE)` -> `discoverServices` -> `requestMtu(247)` ->
     * `CONNECTION_PRIORITY_HIGH` -> CCCD `ENABLE_NOTIFICATION_VALUE` -> framed `Hello`/`HelloReply`
     * -> active page subscriptions (engaging Phase 7 quiet-OLED).
     */
    @SuppressLint("MissingPermission")
    private suspend fun connectAndInitializeDevice(
        device: BluetoothDevice,
        displayName: String?,
    ): Boolean {
        if (!app.hasBleConnectPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth connect permission required",
            )
            return false
        }

        closeGattSilently()
        isHandshakeComplete = false
        negotiatedMtu = BleConstants.MIN_ATT_MTU
        writeChunkSize = 20
        synchronized(subscriptionLock) {
            subscriptionDiffEngine.clear()
        }
        reassembler.reset()

        val boardName = displayName ?: BleConstants.BOARD_NAME
        telemetryStore.setConnectionState(
            BleConnectionState.CONNECTING,
            deviceName = boardName,
            deviceAddress = device.address,
            error = null,
        )

        val connectSignal = CompletableDeferred<Int>()
        connectDeferred = connectSignal

        val gatt = try {
            device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth connect permission denied",
            )
            return false
        } catch (e: Exception) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = "connectGatt failed: ${e.message}",
            )
            return false
        }

        if (gatt == null) {
            telemetryStore.setConnectionState(
                BleConnectionState.ERROR,
                error = "BluetoothGatt returned null",
            )
            return false
        }
        activeGatt = gatt

        try {
            // 1. Await STATE_CONNECTED
            val connectStatus = withTimeout(CONNECT_TIMEOUT_MS) { connectSignal.await() }
            if (connectStatus != BluetoothGatt.GATT_SUCCESS) {
                throw IllegalStateException("GATT connect failed (status=$connectStatus)")
            }

            // 2. Discover services (serialized)
            val discoverStatus = enqueueGattOp(PendingGattOp.DISCOVER_SERVICES) {
                gatt.discoverServices()
            }.getOrThrow()
            if (discoverStatus != BluetoothGatt.GATT_SUCCESS) {
                throw IllegalStateException("Service discovery failed (status=$discoverStatus)")
            }

            // 3. Resolve NUS service, RX, TX, and CCCD
            val nusService = gatt.getService(BleConstants.NUS_SERVICE)
                ?: throw IllegalStateException("Nordic UART Service not found on ${device.address}")
            val rxChar = nusService.getCharacteristic(BleConstants.NUS_RX)
                ?: throw IllegalStateException("NUS RX characteristic missing")
            val txChar = nusService.getCharacteristic(BleConstants.NUS_TX)
                ?: throw IllegalStateException("NUS TX characteristic missing")
            val cccd = txChar.getDescriptor(BleConstants.CCCD_UUID)
                ?: throw IllegalStateException("NUS TX CCCD descriptor missing")

            rxCharacteristic = rxChar
            txCharacteristic = txChar

            // 4. Request MTU 247 (accept any mtu >= 23; Pixel 9 may negotiate 247/251/517)
            val mtuResult = enqueueGattOp(PendingGattOp.REQUEST_MTU) {
                gatt.requestMtu(BleConstants.REQUESTED_MTU)
            }
            if (mtuResult.isFailure) {
                Log.w(TAG, "requestMtu fell back to MTU=$negotiatedMtu: ${mtuResult.exceptionOrNull()?.message}")
            }
            val effectiveMtu = negotiatedMtu.coerceAtLeast(BleConstants.MIN_ATT_MTU)
            writeChunkSize = (effectiveMtu - BleConstants.ATT_HEADER_BYTES)
                .coerceIn(20, BleConstants.WRITE_CHUNK_MAX)
            telemetryStore.setNegotiatedMtu(effectiveMtu)

            // 5. Request high connection priority (fire-and-forget)
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)

            // 6. Enable notifications on NUS_TX and write CCCD (API 33+ vs 29-32)
            if (!gatt.setCharacteristicNotification(txChar, true)) {
                throw IllegalStateException("Failed to enable local NUS_TX notifications")
            }
            val cccdStatus = enqueueGattOp(PendingGattOp.WRITE_DESCRIPTOR) {
                writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            }.getOrThrow()
            if (cccdStatus != BluetoothGatt.GATT_SUCCESS) {
                throw IllegalStateException("CCCD notification enable failed (status=$cccdStatus)")
            }

            // 7. Reset reassembler and run framed Hello / HelloReply handshake
            telemetryStore.setConnectionState(
                BleConnectionState.HANDSHAKING,
                deviceName = boardName,
                deviceAddress = device.address,
                error = null,
            )
            reassembler.reset()
            val helloSignal = CompletableDeferred<LinkPieceData.HelloReply>()
            helloDeferred = helloSignal

            val helloFrame = app.mobileCore.encodeHello()
            writeRxFramed(helloFrame).getOrThrow()

            val helloReply = withTimeout(BleConstants.HELLO_TIMEOUT_MS) {
                helloSignal.await()
            }

            // 8. Connected — publish HelloReply and immediately apply active page subscriptions
            isHandshakeComplete = true
            reconnectBackoffMs = BleConstants.RECONNECT_INITIAL_MS
            telemetryStore.setHelloReply(
                image = helloReply.image,
                version = helloReply.version,
                planId = helloReply.planId,
            )
            telemetryStore.setConnectionState(
                BleConnectionState.CONNECTED,
                deviceName = boardName,
                deviceAddress = device.address,
                error = null,
            )
            applyActiveSubscriptions()
            return true
        } catch (e: CancellationException) {
            closeGattSilently()
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "BLE init failed for ${device.address}: ${e.message}")
            closeGattSilently()
            telemetryStore.clearSessionTelemetry(
                nextState = if (app.idleLeaseController.isActive() && !intentionalDisconnect) {
                    BleConnectionState.RECONNECTING
                } else {
                    BleConnectionState.ERROR
                },
                error = e.message ?: "BLE connection failed",
            )
            return false
        } finally {
            connectDeferred = null
            helloDeferred = null
        }
    }

    private suspend fun enqueueGattOp(
        op: PendingGattOp,
        timeoutMs: Long = BleConstants.GATT_OP_TIMEOUT_MS,
        initiate: () -> Boolean,
    ): Result<Int> = gattQueue.enqueue(
        timeoutMs = timeoutMs,
        initiate = {
            activeGattOp = op
            val started = initiate()
            if (!started) {
                activeGattOp = null
            }
            started
        },
        onComplete = { status ->
            if (activeGattOp == op) {
                activeGattOp = null
            }
            status
        },
    ).also {
        if (activeGattOp == op) {
            activeGattOp = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        chunk: ByteArray,
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                chunk,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            characteristic.value = chunk
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }

    /**
     * Chunks a Rust-encoded `vag_uds_transport::link` frame to `<= min(mtu - 3, 180)` bytes and
     * writes each chunk sequentially through [GattOperationQueue] using `WRITE_TYPE_DEFAULT`.
     */
    private suspend fun writeRxFramed(
        frame: ByteArray,
        timeoutMs: Long = BleConstants.GATT_OP_TIMEOUT_MS,
    ): Result<Unit> {
        val gatt = activeGatt
            ?: return Result.failure(IllegalStateException("Not connected to BLE board"))
        val rxChar = rxCharacteristic
            ?: return Result.failure(IllegalStateException("NUS RX characteristic unavailable"))

        val chunkLimit = writeChunkSize.coerceIn(20, BleConstants.WRITE_CHUNK_MAX)
        var offset = 0
        while (offset < frame.size) {
            val end = minOf(offset + chunkLimit, frame.size)
            val chunk = frame.copyOfRange(offset, end)
            val writeStatus = enqueueGattOp(PendingGattOp.WRITE_CHARACTERISTIC, timeoutMs) {
                if (activeGatt !== gatt) {
                    false
                } else {
                    writeCharacteristicCompat(gatt, rxChar, chunk)
                }
            }.getOrElse { return Result.failure(it) }
            if (writeStatus != BluetoothGatt.GATT_SUCCESS) {
                return Result.failure(IllegalStateException("NUS RX write failed (status=$writeStatus)"))
            }
            offset = end
        }
        return Result.success(Unit)
    }

    /**
     * Diffs active dashboard page slots through [SubscriptionDiffEngine] and sends minimal
     * `Unsubscribe` (first) and `Subscribe` (second) frames via Rust [dev.vagcan.dash.core.MobileCoreBridge].
     */
    private suspend fun applyActiveSubscriptions() = subscriptionMutex.withLock {
        if (!isHandshakeComplete || activeGatt == null) {
            return@withLock
        }

        val desired = app.desiredSubscriptions()
        val (previousActive, diff) = synchronized(subscriptionLock) {
            val prev = subscriptionDiffEngine.activeSubscriptions()
            prev to subscriptionDiffEngine.diffDesired(desired)
        }

        // Coalesce all Unsubscribe + Subscribe frames into a single contiguous byte stream so
        // typical page switches travel in 1 GATT write instead of N sequential round-trips.
        // The ESP32 `link::Reassembler` parses multiple concatenated frames per RX chunk.
        if (diff.toUnsubscribe.isNotEmpty() || diff.toSubscribe.isNotEmpty()) {
            val batch = java.io.ByteArrayOutputStream(
                diff.toUnsubscribe.size * 8 + diff.toSubscribe.size * 20,
            )
            for (subId in diff.toUnsubscribe) {
                batch.write(app.mobileCore.encodeUnsubscribe(subId))
            }
            for (spec in diff.toSubscribe) {
                val encoded = app.mobileCore.encodeSubscribe(
                    sub = spec.subId,
                    requestId = spec.key.requestId,
                    responseId = spec.key.responseId,
                    did = spec.key.did,
                    periodMs = spec.periodMs,
                    priority = spec.priority,
                )
                val frame = encoded.getOrNull()
                if (frame == null) {
                    Log.w(TAG, "encodeSubscribe(${spec.subId}) rejected: ${encoded.exceptionOrNull()?.message}")
                    synchronized(subscriptionLock) {
                        subscriptionDiffEngine.removeByKey(spec.key)
                    }
                    continue
                }
                batch.write(frame)
            }
            val payload = batch.toByteArray()
            if (payload.isNotEmpty()) {
                val writeResult = writeRxFramed(payload)
                if (writeResult.isFailure) {
                    Log.w(
                        TAG,
                        "Batched subscription write (${diff.toUnsubscribe.size} unsub, ${diff.toSubscribe.size} sub, ${payload.size} B) failed: ${writeResult.exceptionOrNull()?.message}",
                    )
                    // Roll back diff state if the board is still connected so the next apply retries cleanly.
                    synchronized(subscriptionLock) {
                        if (isHandshakeComplete && activeGatt != null) {
                            subscriptionDiffEngine.restoreActive(previousActive)
                        }
                    }
                }
            }
        }

        val activeCount = synchronized(subscriptionLock) {
            subscriptionDiffEngine.activeSubscriptions().size
        }
        telemetryStore.setActiveSubscriptionCount(activeCount)
    }

    /**
     * Sequential, strictly read-only UDS `0x19 0x02` DTC reader iterating identified profile ECUs
     * one exchange at a time with `>= 120 ms` pacing to respect board `Guard` rate limits.
     */
    private fun triggerFaultScan(includeAllStatus: Boolean) {
        if (faultScanJob?.isActive == true) {
            return
        }
        faultScanJob = serviceScope.launch {
            scanFaults(includeAllStatus)
        }
    }

    private suspend fun scanFaults(includeAllStatus: Boolean) = faultScanMutex.withLock {
        val profile = app.activeProfileHandle()
        if (profile == null) {
            telemetryStore.updateFaultScan {
                it.copy(
                    scanning = false,
                    progressText = "Import a car profile before scanning faults",
                    includeAllStatus = includeAllStatus,
                )
            }
            return@withLock
        }

        if (!isHandshakeComplete || activeGatt == null) {
            telemetryStore.updateFaultScan {
                it.copy(
                    scanning = false,
                    progressText = "Connect to vagcan-dash before scanning faults",
                    includeAllStatus = includeAllStatus,
                )
            }
            return@withLock
        }

        val units = profile.units()
        val statusMask = if (includeAllStatus) {
            BleConstants.DTC_STATUS_MASK_ALL
        } else {
            BleConstants.DTC_STATUS_MASK_STORED
        }
        val readDtcPdu = app.mobileCore.encodeReadDtcPdu(statusMask)
        val collected = ArrayList<UnitFaultResult>(units.size)

        telemetryStore.updateFaultScan {
            FaultScanState(
                scanning = true,
                progressText = if (units.isEmpty()) "No ECUs in active profile" else "Starting read-only fault scan…",
                scannedAtMs = it.scannedAtMs,
                includeAllStatus = includeAllStatus,
                results = emptyList(),
            )
        }

        var scanCompletedNormally = false
        try {
            for ((index, unit) in units.withIndex()) {
                if (!isHandshakeComplete || activeGatt == null) {
                    collected.add(
                        UnitFaultResult(
                            requestId = unit.requestId,
                            responseId = unit.responseId,
                            unitName = unit.displayLabel(),
                            status = UnitFaultStatus.ERROR,
                            error = "BLE disconnected during scan",
                        ),
                    )
                    break
                }

                val label = unit.displayLabel()
                telemetryStore.updateFaultScan {
                    it.copy(
                        scanning = true,
                        progressText = "Reading ${index + 1}/${units.size}: $label",
                        results = collected.toList(),
                    )
                }

                val seq = allocateRequestSeq()
                val encoded = app.mobileCore.encodeRequest(
                    seq = seq,
                    requestId = unit.requestId,
                    responseId = unit.responseId,
                    pdu = readDtcPdu,
                )

                var disconnectedMidUnit = false
                val result = if (encoded.isFailure) {
                    UnitFaultResult(
                        requestId = unit.requestId,
                        responseId = unit.responseId,
                        unitName = label,
                        status = UnitFaultStatus.REFUSED,
                        error = encoded.exceptionOrNull()?.message ?: "Request rejected by read-only guard",
                    )
                } else {
                    val answerDeferred = CompletableDeferred<LinkOutcomeData>()
                    pendingAnswers[seq] = answerDeferred
                    try {
                        val txRes = writeRxFramed(encoded.getOrThrow())
                        if (txRes.isFailure) {
                            UnitFaultResult(
                                requestId = unit.requestId,
                                responseId = unit.responseId,
                                unitName = label,
                                status = UnitFaultStatus.ERROR,
                                error = txRes.exceptionOrNull()?.message ?: "BLE write failed",
                            )
                        } else {
                            val awaitResult = try {
                                Result.success(
                                    withTimeoutOrNull(BleConstants.DTC_REQUEST_TIMEOUT_MS) {
                                        answerDeferred.await()
                                    },
                                )
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                disconnectedMidUnit = true
                                Result.failure(e)
                            }
                            if (awaitResult.isFailure) {
                                UnitFaultResult(
                                    requestId = unit.requestId,
                                    responseId = unit.responseId,
                                    unitName = label,
                                    status = UnitFaultStatus.ERROR,
                                    error = awaitResult.exceptionOrNull()?.message ?: "BLE disconnected during scan",
                                )
                            } else {
                                when (val outcome = awaitResult.getOrNull()) {
                                    null, LinkOutcomeData.NoAnswer -> UnitFaultResult(
                                        requestId = unit.requestId,
                                        responseId = unit.responseId,
                                        unitName = label,
                                        status = UnitFaultStatus.NO_ANSWER,
                                    )

                                    is LinkOutcomeData.Refused -> UnitFaultResult(
                                        requestId = unit.requestId,
                                        responseId = unit.responseId,
                                        unitName = label,
                                        status = UnitFaultStatus.REFUSED,
                                        error = outcome.reason,
                                    )

                                    is LinkOutcomeData.BusError -> UnitFaultResult(
                                        requestId = unit.requestId,
                                        responseId = unit.responseId,
                                        unitName = label,
                                        status = UnitFaultStatus.BUS_ERROR,
                                        error = outcome.reason,
                                    )

                                    is LinkOutcomeData.Pdu -> {
                                        val decoded = profile.decodeDtcPdu(unit.requestId, outcome.bytes)
                                        decoded.fold(
                                            onSuccess = { dtcs ->
                                                UnitFaultResult(
                                                    requestId = unit.requestId,
                                                    responseId = unit.responseId,
                                                    unitName = label,
                                                    status = UnitFaultStatus.OK,
                                                    faults = dtcs,
                                                )
                                            },
                                            onFailure = { err ->
                                                UnitFaultResult(
                                                    requestId = unit.requestId,
                                                    responseId = unit.responseId,
                                                    unitName = label,
                                                    status = UnitFaultStatus.ERROR,
                                                    error = err.message ?: "DTC decode failed",
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    } finally {
                        pendingAnswers.remove(seq)
                    }
                }

                collected.add(result)
                telemetryStore.updateFaultScan {
                    it.copy(
                        scanning = true,
                        results = collected.toList(),
                    )
                }

                if (disconnectedMidUnit) {
                    break
                }

                if (index + 1 < units.size) {
                    delay(BleConstants.DTC_PACE_MS)
                }
            }
            scanCompletedNormally = true
        } finally {
            telemetryStore.updateFaultScan {
                it.copy(
                    scanning = false,
                    progressText = if (scanCompletedNormally) null else "Fault scan interrupted",
                    scannedAtMs = if (collected.isNotEmpty() || scanCompletedNormally) {
                        System.currentTimeMillis()
                    } else {
                        it.scannedAtMs
                    },
                    includeAllStatus = includeAllStatus,
                    results = collected.toList(),
                )
            }
        }
    }

    private fun startRxConsumerLoop() {
        serviceScope.launch {
            for (chunk in rxNotificationChannel) {
                val pieces = try {
                    reassembler.push(chunk)
                } catch (e: Exception) {
                    telemetryStore.incrementRxFrameErrors(e.message)
                    continue
                }
                for (piece in pieces) {
                    handleLinkPiece(piece)
                }
            }
        }
    }

    private fun handleLinkPiece(piece: LinkPieceData) {
        when (piece) {
            is LinkPieceData.HelloReply -> {
                helloDeferred?.complete(piece)
                telemetryStore.setHelloReply(
                    image = piece.image,
                    version = piece.version,
                    planId = piece.planId,
                )
            }

            is LinkPieceData.Answer -> {
                pendingAnswers.remove(piece.seq)?.complete(piece.outcome)
            }

            is LinkPieceData.Reading -> {
                val key = synchronized(subscriptionLock) {
                    subscriptionDiffEngine.lookupBySubId(piece.sub)
                } ?: return

                when (val outcome = piece.outcome) {
                    is LinkOutcomeData.Pdu -> {
                        val profile = app.activeProfileHandle() ?: return
                        val decoded = profile.decodeReadingPdu(
                            requestId = key.requestId,
                            did = key.did,
                            pdu = outcome.bytes,
                        )
                        decoded.fold(
                            onSuccess = { list ->
                                telemetryStore.recordDecodedReadings(
                                    requestId = key.requestId,
                                    did = key.did,
                                    boardAtMs = piece.atMs,
                                    decoded = list,
                                )
                            },
                            onFailure = {
                                telemetryStore.clearReadingsForDid(
                                    requestId = key.requestId,
                                    did = key.did,
                                    boardAtMs = piece.atMs,
                                )
                            },
                        )
                    }

                    LinkOutcomeData.NoAnswer,
                    is LinkOutcomeData.Refused,
                    is LinkOutcomeData.BusError,
                    -> {
                        telemetryStore.clearReadingsForDid(key.requestId, key.did, piece.atMs)
                    }
                }
            }

            is LinkPieceData.Text -> {
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Log.d(TAG, "Board text (${piece.bytes.size} B)")
                }
            }

            is LinkPieceData.FrameError -> {
                telemetryStore.incrementRxFrameErrors(piece.detail)
            }
        }
    }

    private suspend fun disconnectAndStop() {
        intentionalDisconnect = true
        stopBleScan()
        reconnectJob?.cancel()
        reconnectJob = null
        faultScanJob?.cancel()
        faultScanJob = null
        connectJob?.cancel()
        connectJob = null

        teardownActiveGatt(sendUnsubscribe = true)
        if (!intentionalDisconnect || app.idleLeaseController.isActive()) {
            // A client re-acquired the lease while teardown was in flight — do not stop the service.
            return
        }
        telemetryStore.clearSessionTelemetry(BleConnectionState.DISCONNECTED)

        if (isForegrounded) {
            isForegrounded = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private suspend fun teardownActiveGatt(sendUnsubscribe: Boolean) {
        val activeIds = synchronized(subscriptionLock) {
            subscriptionDiffEngine.clear()
        }
        if (sendUnsubscribe && isHandshakeComplete && activeGatt != null && activeIds.isNotEmpty()) {
            val batch = java.io.ByteArrayOutputStream(activeIds.size * 8)
            for (subId in activeIds) {
                batch.write(app.mobileCore.encodeUnsubscribe(subId))
            }
            val payload = batch.toByteArray()
            if (payload.isNotEmpty()) {
                withTimeoutOrNull(DISCONNECT_UNSUB_BUDGET_MS) {
                    writeRxFramed(payload, timeoutMs = DISCONNECT_UNSUB_BUDGET_MS)
                }
            }
        }
        isHandshakeComplete = false
        failAllPendingRequests(IllegalStateException("BLE link closed"))
        closeGattSilently()
    }

    @SuppressLint("MissingPermission")
    private fun closeGattSilently() {
        activeGattOp = null
        gattQueue.failAll(IllegalStateException("BLE GATT closed"))
        val gatt = activeGatt
        activeGatt = null
        rxCharacteristic = null
        txCharacteristic = null
        if (gatt != null) {
            try {
                gatt.disconnect()
            } catch (_: Exception) {
            }
            try {
                gatt.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun handleUnexpectedDisconnect(gatt: BluetoothGatt, status: Int) {
        // Always close the disconnected BluetoothGatt to prevent Android status=133 leaks.
        try {
            gatt.close()
        } catch (_: Exception) {
        }
        if (activeGatt !== gatt) {
            // Stale disconnect callback from an already-replaced GATT instance; never touch the live link.
            return
        }
        activeGatt = null
        rxCharacteristic = null
        txCharacteristic = null

        isHandshakeComplete = false
        activeGattOp = null
        val disconnectCause = IllegalStateException("GATT disconnected (status=$status)")
        connectDeferred?.completeExceptionally(disconnectCause)
        helloDeferred?.completeExceptionally(disconnectCause)
        gattQueue.failAll(disconnectCause)
        failAllPendingRequests(disconnectCause)
        synchronized(subscriptionLock) {
            subscriptionDiffEngine.clear()
        }
        reassembler.reset()

        if (intentionalDisconnect) {
            telemetryStore.clearSessionTelemetry(BleConnectionState.DISCONNECTED)
            return
        }

        if (app.idleLeaseController.isActive()) {
            telemetryStore.clearSessionTelemetry(
                nextState = BleConnectionState.RECONNECTING,
                error = "Disconnected (status=$status), reconnecting…",
            )
            scheduleReconnect()
        } else {
            telemetryStore.clearSessionTelemetry(BleConnectionState.DISCONNECTED)
            if (isForegrounded) {
                isForegrounded = false
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            stopSelf()
        }
    }

    private fun scheduleReconnect() {
        if (intentionalDisconnect || !app.idleLeaseController.isActive()) return
        if (reconnectJob?.isActive == true) return
        val delayMs = reconnectBackoffMs
        reconnectBackoffMs = (reconnectBackoffMs * 2L).coerceAtMost(BleConstants.RECONNECT_MAX_MS)
        reconnectJob = serviceScope.launch {
            delay(delayMs)
            reconnectJob = null
            if (!intentionalDisconnect && app.idleLeaseController.isActive()) {
                requestConnect()
            }
        }
    }

    private fun failAllPendingRequests(cause: Throwable) {
        val entries = pendingAnswers.entries.toList()
        pendingAnswers.clear()
        for ((_, deferred) in entries) {
            deferred.completeExceptionally(cause)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== activeGatt) {
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runCatching { gatt.close() }
                }
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectDeferred?.complete(status)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                if (connectDeferred?.isActive == true) {
                    connectDeferred?.complete(if (status != BluetoothGatt.GATT_SUCCESS) status else -1)
                }
                serviceScope.launch {
                    handleUnexpectedDisconnect(gatt, status)
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== activeGatt) return
            if (activeGattOp == PendingGattOp.DISCOVER_SERVICES) {
                gattQueue.complete(status)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (gatt !== activeGatt) return
            if (status == BluetoothGatt.GATT_SUCCESS && mtu >= BleConstants.MIN_ATT_MTU) {
                negotiatedMtu = mtu
                writeChunkSize = (mtu - BleConstants.ATT_HEADER_BYTES)
                    .coerceIn(20, BleConstants.WRITE_CHUNK_MAX)
                telemetryStore.setNegotiatedMtu(mtu)
            }
            if (activeGattOp == PendingGattOp.REQUEST_MTU) {
                gattQueue.complete(status)
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (gatt !== activeGatt) return
            if (activeGattOp == PendingGattOp.WRITE_DESCRIPTOR) {
                gattQueue.complete(status)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (gatt !== activeGatt) return
            if (activeGattOp == PendingGattOp.WRITE_CHARACTERISTIC) {
                gattQueue.complete(status)
            }
        }

        // API 33+ (Android 13–17): receives immutable byte array directly without double delivery.
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (gatt !== activeGatt) return
            if (characteristic.uuid == BleConstants.NUS_TX) {
                rxNotificationChannel.trySend(value)
            }
        }

        // API 29–32 legacy callback: strictly guarded so API 33+ NEVER delivers twice.
        @Deprecated("Deprecated in API 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (gatt !== activeGatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                characteristic.uuid == BleConstants.NUS_TX
            ) {
                val value = characteristic.value ?: return
                rxNotificationChannel.trySend(value.copyOf())
            }
        }
    }

    private fun startNotificationUpdaterLoop() {
        serviceScope.launch {
            telemetryStore.state
                .map { formatNotificationText(it) }
                .distinctUntilChanged()
                .collect { text ->
                    if (isForegrounded) {
                        val nm = getSystemService(NotificationManager::class.java) ?: return@collect
                        try {
                            nm.notify(NOTIF_ID, buildNotificationWithText(text))
                        } catch (_: SecurityException) {
                        }
                    }
                }
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "vagcan BLE Telemetry",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Persistent status for the ESP32-C3 BLE telemetry connection"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(state: TelemetryState): Notification =
        buildNotificationWithText(formatNotificationText(state))

    private fun buildNotificationWithText(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = Intent(this, BleTelemetryService::class.java).setAction(ACTION_DISCONNECT)
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("vagcan BLE Telemetry")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Disconnect", disconnectPendingIntent)
            .build()
    }

    private fun formatNotificationText(state: TelemetryState): String {
        val board = state.deviceName ?: state.savedBoardName ?: BleConstants.BOARD_NAME
        return when (state.connectionState) {
            BleConnectionState.CONNECTED -> {
                val rate = String.format(Locale.US, "%.1f rdg/s", state.readingsPerSecond)
                "$board · ${state.activeSubscriptionCount} subs · $rate"
            }

            BleConnectionState.HANDSHAKING -> "Handshaking with $board…"
            BleConnectionState.CONNECTING -> "Connecting to $board…"
            BleConnectionState.SCANNING -> "Scanning for ${BleConstants.BOARD_NAME}…"
            BleConnectionState.RECONNECTING -> "Reconnecting to $board…"
            BleConnectionState.PERMISSION_REQUIRED -> "Bluetooth permission required"
            BleConnectionState.ERROR -> state.lastError ?: "BLE connection error"
            BleConnectionState.DISCONNECTED -> "Disconnected"
        }
    }

    private fun bluetoothAdapter(): BluetoothAdapter? {
        val manager = getSystemService(BluetoothManager::class.java) ?: return null
        return manager.adapter
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice): String? {
        if (!app.hasBleConnectPermission()) return null
        return try {
            device.name
        } catch (_: SecurityException) {
            null
        }
    }

    private fun persistSavedBoard(address: String, name: String?) {
        prefs.edit()
            .putString(KEY_BOARD_ADDRESS, address)
            .putString(KEY_BOARD_NAME, name)
            .apply()
        telemetryStore.setSavedBoard(address, name)
    }

    private fun restoreSavedBoardToStore() {
        val address = prefs.getString(KEY_BOARD_ADDRESS, null)
        val name = prefs.getString(KEY_BOARD_NAME, null)
        telemetryStore.setSavedBoard(address, name)
    }

    private fun allocateRequestSeq(): Int = nextRequestSeqU8(nextRequestSeq.getAndIncrement())

    companion object {
        internal fun nextRequestSeqU8(raw: Int): Int = ((raw - 1) and 0x7FFFFFFF) % 255 + 1
        private const val TAG = "VagcanBleService"
        private const val CHANNEL_ID = "vagcan_ble"
        private const val NOTIF_ID = 1009

        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val AUTO_CONNECT_SCAN_TIMEOUT_MS = 10_000L
        private const val MANUAL_SCAN_DURATION_MS = 15_000L
        private const val DISCONNECT_UNSUB_BUDGET_MS = 1_500L

        const val KEY_BOARD_ADDRESS = "board_address"
        const val KEY_BOARD_NAME = "board_name"

        const val ACTION_CONNECT = "dev.vagcan.dash.ble.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "dev.vagcan.dash.ble.ACTION_DISCONNECT"
        const val ACTION_START_SCAN = "dev.vagcan.dash.ble.ACTION_START_SCAN"
        const val ACTION_STOP_SCAN = "dev.vagcan.dash.ble.ACTION_STOP_SCAN"
        const val ACTION_SELECT_BOARD = "dev.vagcan.dash.ble.ACTION_SELECT_BOARD"
        const val ACTION_APPLY_SUBSCRIPTIONS = "dev.vagcan.dash.ble.ACTION_APPLY_SUBSCRIPTIONS"
        const val ACTION_SCAN_FAULTS = "dev.vagcan.dash.ble.ACTION_SCAN_FAULTS"

        const val EXTRA_BOARD_ADDRESS = "extra_board_address"
        const val EXTRA_BOARD_NAME = "extra_board_name"
        const val EXTRA_INCLUDE_ALL_STATUS = "extra_include_all_status"

        val isRunning = AtomicBoolean(false)
    }
}

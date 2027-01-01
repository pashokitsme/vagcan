package dev.vagcan.dash

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import dev.vagcan.dash.ui.CompanionApp
import dev.vagcan.dash.ui.CompanionViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: CompanionViewModel by viewModels()

    private val openProfileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importFromStream {
                contentResolver.openInputStream(uri)
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        viewModel.refreshPermissions()
        if (!viewModel.hasRequiredBlePermissions()) {
            viewModel.postSnackbar("Bluetooth permissions are required to scan and connect")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        if (savedInstanceState == null && !viewModel.hasRequiredBlePermissions()) {
            requestRuntimePermissions()
        }

        setContent {
            CompanionApp(
                viewModel = viewModel,
                onRequestPermissions = ::requestRuntimePermissions,
                onScanQr = ::launchQrScanner,
                onPickProfileFile = ::launchProfileFilePicker,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForegroundStart()
    }

    override fun onStop() {
        viewModel.onForegroundStop()
        super.onStop()
    }

    private fun launchProfileFilePicker() {
        openProfileLauncher.launch(arrayOf("*/*"))
    }

    private fun launchQrScanner() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        val scanner = GmsBarcodeScanning.getClient(this, options)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue?.trim().orEmpty()
                if (raw.isEmpty()) {
                    viewModel.reportImportError("Scanned QR code did not contain a profile URL")
                } else {
                    viewModel.importFromUrl(raw)
                }
            }
            .addOnCanceledListener {
                // User dismissed scanner cleanly; no error banner needed.
            }
            .addOnFailureListener { err ->
                val detail = CompanionViewModel.sanitizeUserMessage(
                    err.message ?: err.javaClass.simpleName,
                )
                viewModel.reportImportError(
                    "QR scanner unavailable ($detail) — use Enter URL or Import file",
                )
            }
    }

    private fun requestRuntimePermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.BLUETOOTH)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}

package com.fadlan.fotosortir

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import com.fadlan.fotosortir.service.SortirForegroundService
import com.fadlan.fotosortir.sorter.ProgressSortir
import com.fadlan.fotosortir.ui.SortirScreen

class MainActivity : ComponentActivity() {

    private var selectedUriState = mutableStateOf<Uri?>(null)
    private var progressState = mutableStateOf(ProgressSortir())

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            selectedUriState.value = uri
            progressState.value = ProgressSortir()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val progressReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val p = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent?.getSerializableExtra(SortirForegroundService.EXTRA_PROGRESS, ProgressSortir::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent?.getSerializableExtra(SortirForegroundService.EXTRA_PROGRESS) as? ProgressSortir
            }
            if (p != null) {
                progressState.value = p
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val filter = IntentFilter(SortirForegroundService.ACTION_PROGRESS)
        ContextCompat.registerReceiver(
            this,
            progressReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            val uri by selectedUriState
            val progress by progressState

            SortirScreen(
                selectedUri = uri,
                progress = progress,
                onPickFolder = { folderPicker.launch(null) },
                onRunSortir = { dryRun ->
                    val target = uri ?: return@SortirScreen
                    progressState.value = ProgressSortir(isRunning = true, namaFile = "Memulai...")
                    val intent = Intent(this, SortirForegroundService::class.java).apply {
                        action = SortirForegroundService.ACTION_START
                        putExtra(SortirForegroundService.EXTRA_URI, target.toString())
                        putExtra(SortirForegroundService.EXTRA_DRY_RUN, dryRun)
                    }
                    ContextCompat.startForegroundService(this, intent)
                },
                onStopSortir = {
                    val intent = Intent(this, SortirForegroundService::class.java).apply {
                        action = SortirForegroundService.ACTION_STOP
                    }
                    startService(intent)
                }
            )
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(progressReceiver) }
        super.onDestroy()
    }
}

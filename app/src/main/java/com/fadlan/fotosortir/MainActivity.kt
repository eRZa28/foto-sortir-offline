package com.fadlan.fotosortir

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.fadlan.fotosortir.sorter.FotoSorterEngine
import com.fadlan.fotosortir.sorter.HasilSortir
import com.fadlan.fotosortir.ui.SortirScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var selectedUriState = mutableStateOf<Uri?>(null)
    private var isRunningState = mutableStateOf(false)
    private var progressTextState = mutableStateOf("")
    private var hasilState = mutableStateOf<HasilSortir?>(null)

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            selectedUriState.value = uri
            hasilState.value = null
            progressTextState.value = ""
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engine = FotoSorterEngine(this)

        setContent {
            val uri by selectedUriState
            val running by isRunningState
            val progress by progressTextState
            val hasil by hasilState

            SortirScreen(
                selectedUri = uri,
                isRunning = running,
                progressText = progress,
                hasil = hasil,
                onPickFolder = { folderPicker.launch(null) },
                onRunSortir = { dryRun ->
                    val target = uri ?: return@SortirScreen
                    isRunningState.value = true
                    hasilState.value = null
                    CoroutineScope(Dispatchers.IO).launch {
                        val res = engine.prosesFolder(target, dryRun = dryRun) { cur, tot, name ->
                            CoroutineScope(Dispatchers.Main).launch {
                                progressTextState.value = "${if (dryRun) "Pratinjau" else "Memproses"} $cur/$tot: $name"
                            }
                        }
                        withContext(Dispatchers.Main) {
                            hasilState.value = res
                            progressTextState.value = "Selesai."
                            isRunningState.value = false
                        }
                    }
                }
            )
        }
    }
}

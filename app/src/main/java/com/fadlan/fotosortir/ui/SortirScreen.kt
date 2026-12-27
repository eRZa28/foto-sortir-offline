package com.fadlan.fotosortir.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fadlan.fotosortir.sorter.ProgressSortir

@Composable
fun SortirScreen(
    selectedUri: Uri?,
    progress: ProgressSortir,
    onPickFolder: () -> Unit,
    onRunSortir: (dryRun: Boolean) -> Unit,
    onStopSortir: () -> Unit
) {
    val isRunning = progress.isRunning

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Foto Sortir Offline", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Output otomatis di dalam folder pilihanmu: Wajah, Dokumen_Penting, Karantina_Sampah, Lainnya.",
            style = MaterialTheme.typography.bodyMedium
        )

        Button(onClick = onPickFolder, enabled = !isRunning, modifier = Modifier.fillMaxWidth()) {
            Text(if (selectedUri == null) "Pilih Folder Foto" else "Ganti Folder Foto")
        }

        if (selectedUri != null) {
            Text("Folder: ${selectedUri.lastPathSegment}", style = MaterialTheme.typography.bodySmall)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { onRunSortir(true) },
                enabled = selectedUri != null && !isRunning,
                modifier = Modifier.weight(1f)
            ) {
                Text("Pratinjau")
            }
            Button(
                onClick = { onRunSortir(false) },
                enabled = selectedUri != null && !isRunning,
                modifier = Modifier.weight(1f)
            ) {
                Text("Mulai Sortir")
            }
        }

        if (isRunning) {
            OutlinedButton(onClick = onStopSortir, modifier = Modifier.fillMaxWidth()) {
                Text("Hentikan Proses")
            }
        }

        if (progress.total > 0 || isRunning) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        if (progress.isDone) "Selesai" else "Memproses ${progress.current}/${progress.total}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text("${progress.percent}%", style = MaterialTheme.typography.titleMedium)
                }
                LinearProgressIndicator(
                    progress = { (progress.percent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (progress.namaFile.isNotBlank()) {
                    Text("File: ${progress.namaFile}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        progress.hasil?.let { h ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Ringkasan", style = MaterialTheme.typography.titleMedium)
                    Text("Total diproses: ${h.totalDiproses}")
                    Text("Wajah: ${h.wajah}")
                    Text("Dokumen_Penting: ${h.dokumenPenting}")
                    Text("Karantina_Sampah: ${h.sampah} (tidak dihapus otomatis)")
                    Text("Lainnya: ${h.lainnya}")
                    Text("Gagal: ${h.gagal}")
                }
            }
        }
    }
}

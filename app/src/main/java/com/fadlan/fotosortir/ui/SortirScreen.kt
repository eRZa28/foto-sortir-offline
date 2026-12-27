package com.fadlan.fotosortir.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fadlan.fotosortir.sorter.HasilSortir

@Composable
fun SortirScreen(
    selectedUri: Uri?,
    isRunning: Boolean,
    progressText: String,
    hasil: HasilSortir?,
    onPickFolder: () -> Unit,
    onRunSortir: (dryRun: Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Foto Sortir Offline", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Output otomatis dibuat di dalam folder pilihanmu: Wajah, Dokumen_Penting, Karantina_Sampah, Lainnya.",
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

        if (progressText.isNotBlank()) {
            Text(progressText, style = MaterialTheme.typography.bodyMedium)
        }

        hasil?.let { h ->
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

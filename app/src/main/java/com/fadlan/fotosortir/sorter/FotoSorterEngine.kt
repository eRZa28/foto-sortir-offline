package com.fadlan.fotosortir.sorter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.Serializable
import kotlin.math.abs

enum class KategoriSortir(val folderName: String) {
    WAJAH("Wajah"),
    DOKUMEN_PENTING("Dokumen_Penting"),
    KARANTINA_SAMPAH("Karantina_Sampah"),
    LAINNYA("Lainnya")
}

data class HasilSortir(
    val totalDiproses: Int = 0,
    val wajah: Int = 0,
    val dokumenPenting: Int = 0,
    val sampah: Int = 0,
    val lainnya: Int = 0,
    val gagal: Int = 0
) : Serializable

data class ProgressSortir(
    val current: Int = 0,
    val total: Int = 0,
    val percent: Int = 0,
    val namaFile: String = "",
    val isRunning: Boolean = false,
    val isDone: Boolean = false,
    val hasil: HasilSortir? = null
) : Serializable

class FotoSorterEngine(private val context: Context) {

    private val outputFolders = KategoriSortir.entries.map { it.folderName }.toSet()

    private val keywordsPenting = listOf(
        "bukti", "bayar", "transfer", "lunas", "struk", "kwitansi", "invoice",
        "surat", "sertifikat", "nilai", "rapor", "jadwal", "formulir", "kartu",
        "ktp", "sim", "npwp", "tiket", "kode", "otp", "token", "rp", "idr", "total"
    )

    private val faceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setMinFaceSize(0.04f)
            .build()
        FaceDetection.getClient(options)
    }

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun prosesFolder(
        treeUri: Uri,
        dryRun: Boolean = false,
        shouldStop: () -> Boolean = { false },
        onProgress: (ProgressSortir) -> Unit = {}
    ): HasilSortir {
        val rootDir = DocumentFile.fromTreeUri(context, treeUri) ?: return HasilSortir()

        val targetDirs = mutableMapOf<KategoriSortir, DocumentFile>()
        if (!dryRun) {
            KategoriSortir.entries.forEach { kat ->
                val existing = rootDir.findFile(kat.folderName)
                targetDirs[kat] = existing ?: (rootDir.createDirectory(kat.folderName) ?: rootDir)
            }
        }

        val candidates = rootDir.listFiles().filter { file ->
            file.isFile && isImage(file)
        }

        val total = candidates.size
        if (total == 0) {
            val empty = HasilSortir()
            onProgress(ProgressSortir(0, 0, 100, "", isRunning = false, isDone = true, hasil = empty))
            return empty
        }

        val prefs = context.getSharedPreferences("sortir_done_cache", Context.MODE_PRIVATE)
        val cacheKey = "done_${treeUri}"
        val doneSet = if (!dryRun) prefs.getStringSet(cacheKey, emptySet())?.toMutableSet() ?: mutableSetOf() else mutableSetOf()

        var countWajah = 0
        var countDok = 0
        var countSampah = 0
        var countLain = 0
        var countGagal = 0

        candidates.forEachIndexed { index, file ->
            if (shouldStop()) return@forEachIndexed

            val nama = file.name ?: "file_${index + 1}"
            val sig = "$nama:${file.length()}:${file.lastModified()}"
            val pct = (((index + 1).toFloat() / total) * 100).toInt().coerceIn(0, 100)

            onProgress(
                ProgressSortir(
                    current = index + 1,
                    total = total,
                    percent = pct,
                    namaFile = nama,
                    isRunning = true,
                    isDone = false
                )
            )

            if (!dryRun && doneSet.contains(sig)) {
                return@forEachIndexed
            }

            val kategori = klasifikasikan(file)
            if (kategori == null) {
                countGagal++
                return@forEachIndexed
            }

            when (kategori) {
                KategoriSortir.WAJAH -> countWajah++
                KategoriSortir.DOKUMEN_PENTING -> countDok++
                KategoriSortir.KARANTINA_SAMPAH -> countSampah++
                KategoriSortir.LAINNYA -> countLain++
            }

            if (!dryRun) {
                val destDir = targetDirs[kategori] ?: rootDir
                val ok = pindahkanFile(file, destDir, nama)
                if (ok) {
                    doneSet.add(sig)
                } else {
                    countGagal++
                }
            }
        }

        if (!dryRun) {
            prefs.edit().putStringSet(cacheKey, doneSet).apply()
        }

        val hasil = HasilSortir(
            totalDiproses = total,
            wajah = countWajah,
            dokumenPenting = countDok,
            sampah = countSampah,
            lainnya = countLain,
            gagal = countGagal
        )

        onProgress(
            ProgressSortir(
                current = total,
                total = total,
                percent = 100,
                namaFile = "Selesai",
                isRunning = false,
                isDone = true,
                hasil = hasil
            )
        )

        return hasil
    }

    private fun isImage(file: DocumentFile): Boolean {
        val mime = file.type.orEmpty()
        val name = file.name.orEmpty().lowercase()
        if (name in outputFolders) return false
        return mime.startsWith("image/") ||
            name.endsWith(".jpg") || name.endsWith(".jpeg") ||
            name.endsWith(".png") || name.endsWith(".webp")
    }

    private fun klasifikasikan(file: DocumentFile): KategoriSortir? {
        val uri = file.uri
        val bitmap = decodeSampledBitmap(uri, maxSide = 1280) ?: return null
        val image = InputImage.fromBitmap(bitmap, 0)

        val faces = runCatching { Tasks.await(faceDetector.process(image)) }.getOrNull()
        if (faces != null && faces.isNotEmpty()) {
            val maxAreaRatio = faces.maxOf { f ->
                val boxArea = (f.boundingBox.width() * f.boundingBox.height()).toFloat()
                val imgArea = (bitmap.width * bitmap.height).coerceAtLeast(1).toFloat()
                boxArea / imgArea
            }
            if (maxAreaRatio >= 0.005f || faces.size >= 1) {
                bitmap.recycle()
                return KategoriSortir.WAJAH
            }
        }

        val ocrText = runCatching { Tasks.await(textRecognizer.process(image)) }.getOrNull()?.text.orEmpty()
        val lower = ocrText.lowercase()
        val keywordHits = keywordsPenting.count { lower.contains(it) }
        val hasDigitsPattern = Regex("""\b\d{2,}([./-]\d{1,2})+\b|\b\d{6,}\b""").containsMatchIn(lower)
        val skorDokumen = keywordHits * 2 + (if (hasDigitsPattern) 2 else 0) + (if (ocrText.length >= 90) 2 else 0)

        if (skorDokumen >= 4) {
            bitmap.recycle()
            return KategoriSortir.DOKUMEN_PENTING
        }

        val isTiny = (file.length() in 1..25_000) || bitmap.width < 300 || bitmap.height < 300
        val (meanLuma, sharpness) = hitungLumaDanKetajaman(bitmap)
        val isExtremeExposure = meanLuma < 18.0 || meanLuma > 245.0
        val isBlurry = sharpness < 35.0 && ocrText.length < 25

        bitmap.recycle()

        if (isTiny || isExtremeExposure || isBlurry) {
            return KategoriSortir.KARANTINA_SAMPAH
        }

        return KategoriSortir.LAINNYA
    }

    private fun decodeSampledBitmap(uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while (w / sample > maxSide || h / sample > maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }

    private fun hitungLumaDanKetajaman(bitmap: Bitmap): Pair<Double, Double> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return 0.0 to 0.0

        val stepX = (w / 160).coerceAtLeast(1)
        val stepY = (h / 160).coerceAtLeast(1)
        var sumLuma = 0.0
        var count = 0
        var gradSum = 0.0

        for (y in 0 until h - stepY step stepY) {
            for (x in 0 until w - stepX step stepX) {
                val c = bitmap.getPixel(x, y)
                val luma = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                sumLuma += luma
                count++

                val cRight = bitmap.getPixel(x + stepX, y)
                val lumaRight = 0.299 * Color.red(cRight) + 0.587 * Color.green(cRight) + 0.114 * Color.blue(cRight)
                gradSum += abs(luma - lumaRight)
            }
        }
        val mean = if (count > 0) sumLuma / count else 0.0
        val sharp = if (count > 0) gradSum / count else 0.0
        return mean to sharp
    }

    private fun pindahkanFile(source: DocumentFile, destDir: DocumentFile, namaAsli: String): Boolean {
        val namaUnik = buatNamaUnik(destDir, namaAsli)
        val expectedSize = source.length()

        val parentUri = getParentDocumentUri(source.uri)
        if (parentUri != null) {
            val movedUri = runCatching {
                DocumentsContract.moveDocument(
                    context.contentResolver,
                    source.uri,
                    parentUri,
                    destDir.uri
                )
            }.getOrNull()

            if (movedUri != null) {
                val movedDoc = DocumentFile.fromSingleUri(context, movedUri)
                if (movedDoc != null && namaUnik != namaAsli) {
                    runCatching { movedDoc.renameTo(namaUnik) }
                }
                return true
            }
        }

        val mime = source.type ?: "image/jpeg"
        val target = destDir.createFile(mime, namaUnik) ?: return false

        val copyOk = runCatching {
            context.contentResolver.openInputStream(source.uri)?.use { input ->
                context.contentResolver.openOutputStream(target.uri, "wt")?.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            true
        }.getOrDefault(false)

        val targetSize = target.length()
        val verified = copyOk && target.exists() && (expectedSize <= 0L || targetSize == expectedSize)
        if (!verified) {
            target.delete()
            return false
        }
        return source.delete()
    }

    private fun getParentDocumentUri(documentUri: Uri): Uri? {
        return runCatching {
            val treeDocId = DocumentsContract.getTreeDocumentId(documentUri)
            val docId = DocumentsContract.getDocumentId(documentUri)
            val parentId = if (docId.contains(':')) {
                val prefix = docId.substringBefore(':')
                val path = docId.substringAfter(':')
                val lastSlash = path.lastIndexOf('/')
                if (lastSlash > 0) "$prefix:${path.substring(0, lastSlash)}" else treeDocId
            } else {
                treeDocId
            }
            DocumentsContract.buildDocumentUriUsingTree(documentUri, parentId)
        }.getOrNull()
    }

    private fun buatNamaUnik(destDir: DocumentFile, namaAsli: String): String {
        if (destDir.findFile(namaAsli) == null) return namaAsli
        val dot = namaAsli.lastIndexOf('.')
        val base = if (dot > 0) namaAsli.substring(0, dot) else namaAsli
        val ext = if (dot > 0) namaAsli.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$base ($i)$ext"
            if (destDir.findFile(candidate) == null) return candidate
            i++
        }
    }
}

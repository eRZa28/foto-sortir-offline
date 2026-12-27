package com.fadlan.fotosortir.sorter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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
)

class FotoSorterEngine(private val context: Context) {

    private val outputFolders = KategoriSortir.entries.map { it.folderName }.toSet()

    private val keywordsPenting = listOf(
        "bukti", "bayar", "transfer", "lunas", "struk", "kwitansi", "invoice",
        "surat", "sertifikat", "nilai", "rapor", "jadwal", "formulir", "kartu",
        "ktp", "sim", "npwp", "tiket", "kode", "otp", "token", "rp", "idr", "total"
    )

    private val faceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .build()
        FaceDetection.getClient(options)
    }

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun prosesFolder(
        treeUri: Uri,
        dryRun: Boolean = false,
        onProgress: (current: Int, total: Int, namaFile: String) -> Unit = { _, _, _ -> }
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

        var countWajah = 0
        var countDok = 0
        var countSampah = 0
        var countLain = 0
        var countGagal = 0

        candidates.forEachIndexed { index, file ->
            val nama = file.name ?: "file_${index + 1}"
            onProgress(index + 1, candidates.size, nama)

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
                if (!ok) countGagal++
            }
        }

        return HasilSortir(
            totalDiproses = candidates.size,
            wajah = countWajah,
            dokumenPenting = countDok,
            sampah = countSampah,
            lainnya = countLain,
            gagal = countGagal
        )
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
        val bitmap = decodeSampledBitmap(uri, maxSide = 1024) ?: return null

        val image = InputImage.fromBitmap(bitmap, 0)

        val faces = runCatching { Tasks.await(faceDetector.process(image)) }.getOrNull()
        if (faces != null && faces.isNotEmpty()) {
            val maxAreaRatio = faces.maxOf { f ->
                val boxArea = (f.boundingBox.width() * f.boundingBox.height()).toFloat()
                val imgArea = (bitmap.width * bitmap.height).coerceAtLeast(1).toFloat()
                boxArea / imgArea
            }
            if (maxAreaRatio >= 0.02f) {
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
        val mime = source.type ?: "image/jpeg"
        val namaUnik = buatNamaUnik(destDir, namaAsli)
        val target = destDir.createFile(mime, namaUnik) ?: return false

        val copyOk = runCatching {
            context.contentResolver.openInputStream(source.uri)?.use { input ->
                context.contentResolver.openOutputStream(target.uri)?.use { output ->
                    input.copyTo(output)
                }
            }
            true
        }.getOrDefault(false)

        if (!copyOk) {
            target.delete()
            return false
        }
        return source.delete()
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

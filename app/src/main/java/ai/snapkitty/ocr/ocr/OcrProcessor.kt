package ai.snapkitty.ocr.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import ai.snapkitty.ocr.OcrResult
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.time.Instant

class OcrProcessor(private val context: Context) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Process multiple image URIs — picks from gallery/file picker
    fun processImages(
        uris: List<Uri>,
        tag: String,
        onEach: (OcrResult) -> Unit
    ) {
        scope.launch {
            uris.forEachIndexed { index, uri ->
                try {
                    val bitmap = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    } ?: return@forEachIndexed

                    recognizeBitmap(bitmap, tag, index) { result ->
                        withContext(Dispatchers.Main) { onEach(result) }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    // Process a single camera bitmap
    fun processBitmap(
        bitmap: Bitmap,
        tag: String,
        onResult: (OcrResult) -> Unit
    ) {
        scope.launch {
            recognizeBitmap(bitmap, tag, 0) { result ->
                withContext(Dispatchers.Main) { onResult(result) }
            }
        }
    }

    private suspend fun recognizeBitmap(
        bitmap: Bitmap,
        tag: String,
        pageIndex: Int,
        onResult: suspend (OcrResult) -> Unit
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)

        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val text = visionText.text.trim()

                // Confidence: average block confidence
                val confidences = visionText.textBlocks
                    .flatMap { it.lines }
                    .flatMap { it.elements }
                    .mapNotNull { it.confidence }
                val avgConf = if (confidences.isNotEmpty())
                    "%.1f%%".format(confidences.average() * 100)
                else "N/A"

                val wordCount = text.split("\\s+".toRegex()).filter { it.isNotBlank() }.size
                val ts = Instant.now().toString()
                val wormHash = sha256("$tag:$pageIndex:$ts:$text").take(16)

                val result = OcrResult(
                    tag       = tag,
                    text      = text,
                    wordCount = wordCount,
                    confidence = avgConf,
                    wormHash  = wormHash,
                    timestamp = ts,
                    pageIndex = pageIndex
                )

                scope.launch { onResult(result) }
                if (cont.isActive) cont.resume(Unit) {}
            }
            .addOnFailureListener { e ->
                e.printStackTrace()
                if (cont.isActive) cont.resume(Unit) {}
            }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun cleanup() {
        recognizer.close()
        scope.cancel()
    }
}

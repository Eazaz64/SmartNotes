package com.eazaz.smartnotes.data

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/** Reads printed text from a picture, fully offline (English/Latin letters and numbers). */
object TextGrabber {
    suspend fun read(bitmap: android.graphics.Bitmap): String? = suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result.text) }
            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            .addOnCompleteListener { recognizer.close() }
    }

    suspend fun read(context: Context, file: File): String? = suspendCancellableCoroutine { cont ->
        val image = runCatching { InputImage.fromFilePath(context, Uri.fromFile(file)) }.getOrNull()
        if (image == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(image)
            .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result.text) }
            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            .addOnCompleteListener { recognizer.close() }
    }
}

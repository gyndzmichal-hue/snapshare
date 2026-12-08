package pl.snapshare

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread
import kotlin.math.max

class MainActivity : ComponentActivity() {

    private lateinit var status: TextView
    private var openedViaShare = false

    private val picker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) process(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (24 * resources.displayMetrics.density).toInt()

        val button = Button(this).apply {
            text = "Wybierz zdjęcie z galerii"
            setOnClickListener {
                picker.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly
                    )
                )
            }
        }
        status = TextView(this).apply {
            text = "Wybierz zdjęcie, a otworzy się w Snapchacie jako gotowy snap."
            gravity = Gravity.CENTER
            setPadding(0, pad, 0, 0)
        }

        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(pad, pad, pad, pad)
                addView(button)
                addView(status)
            }
        )

        // Uruchomienie przez "Udostępnij" z galerii
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                openedViaShare = true
                process(uri)
            }
        }
    }

    private fun process(uri: Uri) {
        status.text = "Przygotowuję zdjęcie..."
        thread {
            try {
                val file = cleanCopy(uri)
                runOnUiThread { shareToSnapchat(file) }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Nie udało się wczytać zdjęcia: ${e.message}" }
            }
        }
    }

    /**
     * Dekoduje zdjęcie (z poprawnym obrotem) i zapisuje je od nowa jako JPEG.
     * Nowy plik nie ma starych metadanych EXIF (data zrobienia, GPS, model telefonu).
     */
    private fun cleanCopy(uri: Uri): File {
        val source = ImageDecoder.createSource(contentResolver, uri)
        val bitmap: Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val maxSide = 2560
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).toInt(),
                    (info.size.height * scale).toInt()
                )
            }
        }

        val dir = File(cacheDir, "snaps").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }

        val out = File(dir, "IMG_${System.currentTimeMillis()}.jpg")
        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return out
    }

    private fun shareToSnapchat(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage("com.snapchat.android")
        }
        try {
            startActivity(send)
            status.text = "Gotowe. Snapchat otwarty ze zdjęciem."
            if (openedViaShare) finish()
        } catch (e: ActivityNotFoundException) {
            status.text = "Snapchat nie jest zainstalowany na tym telefonie."
        }
    }
}

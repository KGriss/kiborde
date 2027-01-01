package dev.kiborde.feature.images

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Transparent trampoline activity: a keyboard cannot show the system Photo Picker itself, so
 * this invisible activity launches it, copies the chosen images into `filesDir/saved_media/`
 * ("Mes images") and finishes. The image panel observes [ImageStore.mine] and updates by itself.
 */
class ImportImagesActivity : ComponentActivity() {

    private val picker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_ITEMS)) { uris ->
        if (uris.isEmpty()) {
            finish()
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            // Copy while the activity is alive: the picker's URI grants are tied to it.
            val n = ImageStore.get(applicationContext).importUris(uris)
            val msg = when (n) {
                0 -> "Aucune image importée"
                1 -> "1 image importée"
                else -> "$n images importées"
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    companion object {
        private const val MAX_ITEMS = 10

        fun launch(context: Context) {
            context.startActivity(
                Intent(context, ImportImagesActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }
}

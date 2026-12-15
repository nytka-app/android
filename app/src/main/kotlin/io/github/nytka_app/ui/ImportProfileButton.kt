package io.github.nytka_app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.nytka_app.R
import io.github.nytka_app.capture.ProfileStore

/**
 * Lets the user pick a recorder profile file (`docs/reference/recorder-profiles.md`). [onResult] gets null when the
 * profile joined the catalog, else the sentence that says which field was refused.
 */
@Composable
fun ImportProfileButton(onResult: (String?) -> Unit) {
    val context = LocalContext.current
    val store = remember { ProfileStore(context) }
    val unreadable = stringResource(R.string.profile_import_unreadable)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val text =
                    runCatching {
                        context.contentResolver
                            .openInputStream(uri)
                            ?.use { it.readBytes() }
                            ?.takeIf { it.size <= MAX_BYTES }
                            ?.decodeToString()
                    }.getOrNull()
                onResult(if (text == null) unreadable else store.import(text))
            }
        }
    OutlinedButton(onClick = { picker.launch(arrayOf("application/json", "text/plain")) }) {
        Text(stringResource(R.string.profile_import))
    }
}

/** A profile is a few hundred bytes; a far larger file is not one, and parsing it would only waste memory. */
private const val MAX_BYTES = 64 * 1024

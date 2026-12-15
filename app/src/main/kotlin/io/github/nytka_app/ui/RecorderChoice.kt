package io.github.nytka_app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.nytka_app.R
import io.github.nytka_app.pendant.RecorderModel

/**
 * Which recorder to pair, from [models] (the whole catalog: built-in drivers, bundled profiles and imported ones).
 * [selected] starts as Omi and only the user changes it. Once a recorder is picked, the chooser says where its
 * protocol comes from and when that was read, and, if nobody has run it on the real recorder, that it is not verified.
 */
@Composable
fun RecorderChoice(
    selected: RecorderModel,
    onSelect: (RecorderModel) -> Unit,
    models: List<RecorderModel> = RecorderModel.entries,
) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        models.forEach { model ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(model == selected, role = Role.RadioButton, onClick = { onSelect(model) }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(model == selected, onClick = null)
                Text(model.displayName, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text(
            sourceLine(selected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!selected.verifiedOnHardware) {
            Text(stringResource(R.string.recorder_unverified), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.recorder_unverified_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun sourceLine(model: RecorderModel): String =
    model.sourceDate?.let { stringResource(R.string.recorder_source_dated, model.source, it) }
        ?: stringResource(R.string.recorder_source, model.source)

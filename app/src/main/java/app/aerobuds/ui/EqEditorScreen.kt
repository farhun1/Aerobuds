package app.aerobuds.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aerobuds.ui.components.*

@Composable
fun EqEditorScreen(
    draft: EqDraft,
    onDraft: (EqDraft) -> Unit,
    saving: Boolean,
    canSend: Boolean,
    onSave: () -> Unit,
    onClose: () -> Unit,
    status: @Composable () -> Unit,
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    fun leave() {
        // Leaving mid-save could not stop the save, so wait for its result.
        if (saving) return
        if (draft.dirty) confirmDiscard = true else onClose()
    }
    BackHandler { leave() }
    ScreenColumn {
        BackButton("Back", ::leave, enabled = !saving)
        ScreenTitle(if (draft.source.id == 0) "New equalizer" else "Edit equalizer")
        status()
        OutlinedTextField(
            draft.name,
            { typed ->
                val text = typed.replace("\n", "")
                val cut = limitUtf8(text)
                // Typing into a full name must not push characters off the end.
                if (cut == text || text.length - draft.name.length != 1) onDraft(draft.copy(name = cut))
            },
            Modifier.fillMaxWidth(),
            enabled = !saving,
            label = { Text("Name") },
            supportingText = { Text("${draft.name.encodeToByteArray().size} of $EQ_NAME_MAX_BYTES bytes") },
            singleLine = true,
        )
        Panel {
            EqBands(draft.source.frequencies, draft.gains, draft.source.min, draft.source.max, !saving) { i, db -> onDraft(draft.withGain(i, db)) }
            Hint("Gain in dB, frequency in Hz. Nothing is sent until you save.")
            LinkButton("Reset to flat", { onDraft(draft.flat()) }, enabled = !saving)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Save", onSave, enabled = canSend && draft.name.isNotBlank())
            SecondaryButton("Cancel", ::leave, enabled = !saving)
        }
        if (draft.name.isBlank()) Hint("Enter a name to save.")
    }
    if (confirmDiscard) ConfirmDialog(
        "Discard changes?", "Your edits to this equalizer have not been saved.", "Discard",
        { confirmDiscard = false; onClose() }, { confirmDiscard = false }, "Keep editing",
    )
}

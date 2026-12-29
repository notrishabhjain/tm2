package com.taskmind.ui.twin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.taskmind.contacts.ContactLookup
import com.taskmind.data.repo.TwinBrain
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

/**
 * A nudge, ready to send - by the user. TaskMind opens WhatsApp or the mail
 * app with the words typed in; pressing send is theirs.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NudgeSheet(
    draft: TwinBrain.Draft,
    onTextChange: (String) -> Unit,
    /** Called with how it went out: "WhatsApp", "email", "shared", "copied". */
    onSent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.card)
                .padding(bottom = Space.breath),
        ) {
            Text(
                (if (draft.reply) "Reply to " else "Nudge ") + draft.person,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                when {
                    draft.voiceExamples > 0 -> "Drafted in your style, from ${draft.voiceExamples} of your own messages to them. Change anything, then send it yourself."
                    draft.usedModel -> "Drafted for you. Change anything, then send it yourself."
                    else -> "A starting point. Change anything, then send it yourself."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.step))
            OutlinedTextField(
                value = draft.text,
                onValueChange = onTextChange,
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
            )
            Spacer(Modifier.height(Space.step))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                if (draft.email != null) {
                    Button(onClick = {
                        if (ContactLookup.email(context, draft.email, draft.subject, draft.text)) onSent("email")
                    }) { Text("Reply by email") }
                } else {
                    Button(onClick = {
                        if (ContactLookup.whatsappWithText(context, draft.phone, draft.text)) onSent("WhatsApp")
                    }) { Text(if (draft.phone != null) "Open in WhatsApp" else "WhatsApp…") }
                }
                PlainButton(onClick = {
                    ContactLookup.share(context, draft.text)
                    onSent("shared")
                }) { Text("Share…") }
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(draft.text))
                    onSent("copied")
                }) { Text("Copy") }
            }
            if (draft.email == null && draft.phone == null) {
                Spacer(Modifier.height(Space.tight))
                Text(
                    "No saved number for ${draft.person}, so WhatsApp will ask which chat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

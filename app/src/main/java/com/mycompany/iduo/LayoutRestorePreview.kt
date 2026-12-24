package com.mycompany.iduo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

@Composable
internal fun LayoutRestorePreview(preview: LayoutImportPreview, onRestore: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel, modifier = Modifier.testTag("layout-restore-preview"),
        title = { Text(stringResource(R.string.restore_review_title)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.restore_counts, preview.appCount, preview.folderCount, preview.widgetCount))
                if (preview.layout.leadingSlots.any { it != null } || preview.layout.widgetPlacements.any { it.page == -1 })
                    Text(stringResource(R.string.restore_includes_unfolded), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.restore_also_restores))
                Text(stringResource(R.string.restore_background_excluded),
                    style = MaterialTheme.typography.bodySmall)
                if (preview.missingApps.isNotEmpty()) {
                    Text(stringResource(R.string.restore_unavailable_apps, preview.missingApps.size), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    preview.missingApps.forEach { saved ->
                        val label = saved.substringAfterLast('(').removeSuffix(")").takeIf { it.isNotBlank() } ?: stringResource(R.string.restore_unavailable_app)
                        Text(stringResource(R.string.restore_unavailable_app_detail, label))
                    }
                }
                if (preview.profileIssues.isNotEmpty()) {
                    Text(stringResource(R.string.restore_profile_attention), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    preview.profileIssues.forEach { issue ->
                        Text(stringResource(R.string.restore_profile_detail, stringResource(R.string.backup_profile_requires_mapping,
                            issue.title, profileLabelForDisplay(issue.profileLabel))))
                    }
                }
                val reconnect = preview.layout.widgetPlacements.count { it.id == NEEDS_BINDING_WIDGET }
                if (reconnect > 0) Text(stringResource(R.string.restore_reconnect_note, reconnect))
                Text(stringResource(R.string.restore_nothing_changes), style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { Button(onClick = onRestore, modifier = Modifier.testTag("layout-restore-apply")) { Text(stringResource(R.string.restore_apply)) } },
        dismissButton = { TextButton(onClick = onCancel, modifier = Modifier.testTag("layout-restore-cancel")) { Text(stringResource(R.string.restore_cancel)) } })
}

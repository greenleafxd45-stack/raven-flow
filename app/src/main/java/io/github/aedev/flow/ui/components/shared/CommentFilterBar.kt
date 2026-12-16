package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.comments.filter.CommentFilterStore
import io.github.aedev.flow.data.model.Comment

/** Search the loaded comments, hide promotional ones, and manage the channels blocked everywhere. */
@Composable
internal fun CommentFilterBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val filters by CommentFilterStore.state.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }
    var blockedOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { CommentFilterStore.ensureLoaded(context) }

    Row(
        modifier = modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowSearchField(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.comments_search_hint),
            onClear = { onQueryChange("") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            modifier = Modifier.weight(1f),
        )
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Outlined.FilterList, contentDescription = stringResource(R.string.comments_filters))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.comments_hide_sponsored)) },
                    leadingIcon = { Checkbox(checked = filters.hideSponsored, onCheckedChange = null) },
                    onClick = { CommentFilterStore.setHideSponsored(context, !filters.hideSponsored) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.comments_blocked_channels, filters.blocked.size)) },
                    leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        blockedOpen = true
                    },
                )
            }
        }
    }

    if (blockedOpen) {
        AlertDialog(
            onDismissRequest = { blockedOpen = false },
            title = { Text(stringResource(R.string.comments_blocked_title)) },
            text = {
                if (filters.blocked.isEmpty()) {
                    Text(stringResource(R.string.comments_blocked_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn {
                        items(filters.blocked.entries.toList(), key = { it.key }) { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(entry.value.ifBlank { entry.key }, modifier = Modifier.weight(1f), maxLines = 1)
                                TextButton(onClick = { CommentFilterStore.unblock(context, entry.key) }) {
                                    Text(stringResource(R.string.comments_unblock))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { blockedOpen = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

/** The small menu on a comment's header that blocks its channel from every video. */
@Composable
internal fun CommentOverflowMenu(
    comment: Comment,
    modifier: Modifier = Modifier,
) {
    val key = commentAuthorChannelRef(comment)
    if (key.isBlank() || comment.isCreator) return
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.comments_more_actions),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.comments_block_channel, comment.author)) },
                leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                onClick = {
                    open = false
                    CommentFilterStore.block(context, key, comment.author)
                },
            )
        }
    }
}

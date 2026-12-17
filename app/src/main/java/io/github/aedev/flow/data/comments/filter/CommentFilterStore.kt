package io.github.aedev.flow.data.comments.filter

import android.content.Context
import android.util.Log
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.model.Comment
import io.github.aedev.flow.ui.components.shared.commentAuthorChannelRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What the viewer has chosen to keep out of the comments: promotional comments, and every comment from
 * channels they blocked, on every video.
 */
object CommentFilterStore {
    private const val TAG = "CommentFilterStore"

    data class State(
        val hideSponsored: Boolean = false,
        /** Channel key to the name it had when blocked. */
        val blocked: Map<String, String> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var loaded = false

    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = PlayerPreferences(context.applicationContext)
        try {
            val hide = prefs.commentHideSponsored.first()
            val blocked =
                prefs.commentBlockedChannels
                    .first()
                    ?.let { runCatching { json.decodeFromString(mapSerializer, it) }.getOrNull() }
                    .orEmpty()
            _state.value = State(hideSponsored = hide, blocked = blocked)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load comment filters", e)
        }
        loaded = true
    }

    fun setHideSponsored(
        context: Context,
        enabled: Boolean,
    ) {
        _state.value = _state.value.copy(hideSponsored = enabled)
        scope.launch { runCatching { PlayerPreferences(context.applicationContext).setCommentHideSponsored(enabled) } }
    }

    fun block(
        context: Context,
        key: String,
        name: String,
    ) {
        if (key.isBlank()) return
        val next = _state.value.blocked + (key.trim().lowercase() to name)
        _state.value = _state.value.copy(blocked = next)
        persistBlocked(context, next)
    }

    fun unblock(
        context: Context,
        key: String,
    ) {
        val next = _state.value.blocked - key
        _state.value = _state.value.copy(blocked = next)
        persistBlocked(context, next)
    }

    private fun persistBlocked(
        context: Context,
        blocked: Map<String, String>,
    ) {
        scope.launch {
            runCatching { PlayerPreferences(context.applicationContext).setCommentBlockedChannels(json.encodeToString(mapSerializer, blocked)) }
        }
    }

    private fun isBlocked(
        comment: Comment,
        state: State,
    ): Boolean = state.blocked.isNotEmpty() && commentAuthorChannelRef(comment).trim().lowercase() in state.blocked

    private fun isHidden(
        comment: Comment,
        state: State,
    ): Boolean = isBlocked(comment, state) || (state.hideSponsored && CommentSponsorDetector.isPromotional(comment.text))

    private fun matches(
        comment: Comment,
        query: String,
    ): Boolean = comment.text.contains(query, ignoreCase = true) || comment.author.contains(query, ignoreCase = true)

    /**
     * [comments] with the hidden ones removed, replies included, and, when [query] is set, only the
     * comments or threads that mention it.
     */
    fun visible(
        comments: List<Comment>,
        state: State,
        query: String,
    ): List<Comment> {
        val needle = query.trim()
        if (needle.isEmpty() && !state.hideSponsored && state.blocked.isEmpty()) return comments
        return comments
            .asSequence()
            .filterNot { isHidden(it, state) }
            .map { c -> if (c.replies.isEmpty()) c else c.copy(replies = c.replies.filterNot { isHidden(it, state) }) }
            .filter { c -> needle.isEmpty() || matches(c, needle) || c.replies.any { matches(it, needle) } }
            .toList()
    }
}

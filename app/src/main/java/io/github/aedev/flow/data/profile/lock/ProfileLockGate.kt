package io.github.aedev.flow.data.profile.lock

import android.content.Context
import android.os.Handler
import android.util.Log
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.aedev.flow.data.profile.ActiveProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Whether the running profile's own lock is in the way. It locks when the profile opens, which is also
 * what happens after a switch into it, and again after the app has been away for a minute.
 */
object ProfileLockGate {
    private const val AWAY_LOCKS_AFTER_MS = 60_000L
    private const val FREE_TRIES = 5
    private const val PENALTY_STEP_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _locked = MutableStateFlow<Boolean?>(null)

    /** Null until the lock is known, so nothing is shown for a frame before it. */
    val locked: StateFlow<Boolean?> = _locked.asStateFlow()

    @Volatile private var installed = false
    private var leftAt = 0L
    private var failures = 0
    private var blockedUntil = 0L

    private val _blockedForMs = MutableStateFlow(0L)

    /** Milliseconds a wrong-PIN penalty has left, 0 when none. */
    val blockedForMs: StateFlow<Long> = _blockedForMs.asStateFlow()

    private lateinit var appContext: Context

    private fun profileId(context: Context): String = ActiveProfile.get(context).id.ifBlank { DEFAULT_ID }

    val runningProfileId: String
        get() = profileId(appContext)

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
        }
        appContext = context.applicationContext
        scope.launch {
            // Whatever goes wrong here, the app must still open; it is never left waiting on the lock.
            _locked.value =
                try {
                    ProfileLockStore.ensureLoaded(appContext)
                    ProfileLockStore.hasLock(profileId(appContext))
                } catch (e: Exception) {
                    Log.e("ProfileLockGate", "Could not read the profile lock; opening without it", e)
                    false
                }
        }
        Handler(Looper.getMainLooper()).post {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStop(owner: LifecycleOwner) {
                        leftAt = SystemClock.elapsedRealtime()
                    }

                    override fun onStart(owner: LifecycleOwner) {
                        val away = leftAt != 0L && SystemClock.elapsedRealtime() - leftAt >= AWAY_LOCKS_AFTER_MS
                        if (away && _locked.value == false && ProfileLockStore.hasLock(profileId(appContext))) _locked.value = true
                    }
                },
            )
        }
    }

    /** Tries [pin]; true opens the profile. Too many wrong tries in a row make the next ones wait. */
    suspend fun tryUnlock(pin: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < blockedUntil) {
            _blockedForMs.value = blockedUntil - now
            return false
        }
        val ok = ProfileLockStore.verify(appContext, profileId(appContext), pin)
        if (ok) {
            failures = 0
            blockedUntil = 0L
            _blockedForMs.value = 0L
            _locked.value = false
        } else {
            failures++
            if (failures >= FREE_TRIES) {
                val wait = PENALTY_STEP_MS * (failures - FREE_TRIES + 1)
                blockedUntil = SystemClock.elapsedRealtime() + wait
                _blockedForMs.value = wait
            }
        }
        return ok
    }

    fun clearPenaltyDisplay() {
        _blockedForMs.value = 0L
    }

    const val DEFAULT_ID = "default"
}

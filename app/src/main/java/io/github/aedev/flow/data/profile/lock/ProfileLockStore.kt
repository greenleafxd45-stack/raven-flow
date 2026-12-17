package io.github.aedev.flow.data.profile.lock

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/** One profile's lock: the PIN's hash and its length, never the PIN. */
@Serializable
data class ProfileLockRecord(
    val salt: String,
    val hash: String,
    val iterations: Int,
    val length: Int,
)

@Serializable
data class ProfileLocks(
    val records: Map<String, ProfileLockRecord> = emptyMap(),
)

/**
 * The lock each profile has chosen, kept in one device-wide file so the lock screen can check any
 * profile's PIN. A profile with no record has no lock.
 */
object ProfileLockStore {
    private const val TAG = "ProfileLockStore"
    const val MIN_PIN = 4
    const val MAX_PIN = 8

    private object LocksSerializer : Serializer<ProfileLocks> {
        override val defaultValue = ProfileLocks()

        override suspend fun readFrom(input: InputStream): ProfileLocks =
            try {
                val text = input.bufferedReader().readText()
                if (text.isBlank()) defaultValue else Json { ignoreUnknownKeys = true }.decodeFromString<ProfileLocks>(text)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read profile locks", e)
                defaultValue
            }

        override suspend fun writeTo(
            t: ProfileLocks,
            output: OutputStream,
        ) {
            output.write(Json.encodeToString(t).toByteArray())
        }
    }

    private var store: DataStore<ProfileLocks>? = null
    private val _locked = MutableStateFlow<Set<String>>(emptySet())

    /** Ids of the profiles that have a lock. */
    val lockedIds: StateFlow<Set<String>> = _locked.asStateFlow()

    @Volatile private var records: Map<String, ProfileLockRecord> = emptyMap()

    @Volatile private var loaded = false

    private fun store(context: Context): DataStore<ProfileLocks> =
        store ?: synchronized(this) {
            store ?: DataStoreFactory
                .create(
                    serializer = LocksSerializer,
                    produceFile = { ProfileFiles.dataStore(context.applicationContext, StoreScope.DEVICE, "flow_profile_locks_v1.json") },
                ).also { store = it }
        }

    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        try {
            val read = store(context).data.first()
            records = read.records
            _locked.value = read.records.keys
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load profile locks", e)
        }
        loaded = true
    }

    fun hasLock(profileId: String): Boolean = profileId in records

    fun pinLength(profileId: String): Int = records[profileId]?.length ?: 0

    fun isValidPin(pin: String): Boolean = pin.length in MIN_PIN..MAX_PIN && pin.all { it in '0'..'9' }

    /** Sets or replaces [profileId]'s lock. */
    suspend fun setPin(
        context: Context,
        profileId: String,
        pin: String,
    ): Boolean {
        if (!isValidPin(pin)) return false
        ensureLoaded(context)
        val hashed = withContext(Dispatchers.Default) { PinHasher.hash(pin) }
        val record = ProfileLockRecord(hashed.salt, hashed.hash, hashed.iterations, pin.length)
        val next = records + (profileId to record)
        return persist(context, next)
    }

    suspend fun remove(
        context: Context,
        profileId: String,
    ): Boolean {
        ensureLoaded(context)
        return persist(context, records - profileId)
    }

    suspend fun verify(
        context: Context,
        profileId: String,
        pin: String,
    ): Boolean {
        ensureLoaded(context)
        val record = records[profileId] ?: return true
        return withContext(Dispatchers.Default) { PinHasher.matches(pin, record.salt, record.hash, record.iterations) }
    }

    /** Forgets a deleted profile's lock. */
    suspend fun forget(
        context: Context,
        profileId: String,
    ) {
        ensureLoaded(context)
        if (profileId in records) persist(context, records - profileId)
    }

    private suspend fun persist(
        context: Context,
        next: Map<String, ProfileLockRecord>,
    ): Boolean =
        try {
            store(context).updateData { ProfileLocks(next) }
            records = next
            _locked.value = next.keys
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save profile locks", e)
            false
        }
}

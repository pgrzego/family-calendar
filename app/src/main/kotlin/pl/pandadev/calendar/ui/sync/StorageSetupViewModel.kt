package pl.pandadev.calendar.ui.sync

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.pandadev.calendar.data.sync.SetupResult
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.data.sync.SyncError
import pl.pandadev.calendar.data.sync.SyncScheduler

sealed interface SetupMessage {
    data object InvalidInput : SetupMessage

    data object BucketInUse : SetupMessage

    data object AlreadyConfigured : SetupMessage

    data class Sync(val error: SyncError) : SetupMessage
}

data class StorageSetupUiState(
    val bucket: String = "",
    val accessKeyId: String = "",
    val secretKey: String = "",
    val working: Boolean = false,
    val message: SetupMessage? = null,
    /** Shown once after a successful setup. Never stored. */
    val recoveryCode: String? = null,
)

/** First phone: connects the family to the bucket (doc/sync.md, Pairing and first sync). */
class StorageSetupViewModel(
    private val engine: SyncEngine,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    private val mutableState = MutableStateFlow(StorageSetupUiState())
    val state: StateFlow<StorageSetupUiState> = mutableState.asStateFlow()

    fun onBucketChange(value: String) =
        mutableState.update { it.copy(bucket = value.trim().lowercase(), message = null) }

    fun onAccessKeyIdChange(value: String) = mutableState.update { it.copy(accessKeyId = value.trim(), message = null) }

    fun onSecretKeyChange(value: String) = mutableState.update { it.copy(secretKey = value.trim(), message = null) }

    fun connect() {
        val current = mutableState.value
        if (current.working) return
        mutableState.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            val result = engine.setUpFirstPhone(current.bucket, current.accessKeyId, current.secretKey, Build.MODEL)
            mutableState.update {
                when (result) {
                    is SetupResult.Done -> it.copy(working = false, secretKey = "", recoveryCode = result.recoveryCode)
                    SetupResult.InvalidInput -> it.copy(working = false, message = SetupMessage.InvalidInput)
                    SetupResult.BucketInUse -> it.copy(working = false, message = SetupMessage.BucketInUse)
                    SetupResult.AlreadyConfigured, SetupResult.NoFamily ->
                        it.copy(working = false, message = SetupMessage.AlreadyConfigured)
                    is SetupResult.Failed -> it.copy(working = false, message = SetupMessage.Sync(result.error))
                }
            }
            if (result is SetupResult.Done) scheduler.syncNow()
        }
    }

    override fun onCleared() {
        mutableState.update { it.copy(secretKey = "", recoveryCode = null) }
    }
}

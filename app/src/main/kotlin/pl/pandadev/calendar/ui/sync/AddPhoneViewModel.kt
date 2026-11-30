package pl.pandadev.calendar.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.pandadev.calendar.data.sync.PairingCodeResult
import pl.pandadev.calendar.data.sync.SyncEngine

data class AddPhoneUiState(
    val accessKeyId: String = "",
    val secretKey: String = "",
    val working: Boolean = false,
    val message: SetupMessage? = null,
    /** The pairing code, while it's shown. It contains the family secret. */
    val code: String? = null,
) {
    override fun toString(): String = "AddPhoneUiState(working=$working, showingCode=${code != null})"
}

/** On a paired phone: builds the QR code for a new phone (doc/security.md, Pairing). */
class AddPhoneViewModel(private val engine: SyncEngine) : ViewModel() {
    private val mutableState = MutableStateFlow(AddPhoneUiState())
    val state: StateFlow<AddPhoneUiState> = mutableState.asStateFlow()

    fun onAccessKeyIdChange(value: String) = mutableState.update { it.copy(accessKeyId = value.trim(), message = null) }

    fun onSecretKeyChange(value: String) = mutableState.update { it.copy(secretKey = value.trim(), message = null) }

    fun showCode() {
        val current = mutableState.value
        if (current.working) return
        mutableState.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            val result = engine.pairingCode(current.accessKeyId, current.secretKey)
            mutableState.update {
                when (result) {
                    is PairingCodeResult.Code -> it.copy(working = false, secretKey = "", code = result.text)
                    PairingCodeResult.InvalidInput -> it.copy(working = false, message = SetupMessage.InvalidInput)
                    PairingCodeResult.NotConfigured ->
                        it.copy(working = false, message = SetupMessage.AlreadyConfigured)
                    is PairingCodeResult.Failed -> it.copy(working = false, message = SetupMessage.Sync(result.error))
                }
            }
        }
    }

    /** After two minutes, or when the screen closes, the code is dropped. */
    fun hideCode() = mutableState.update { AddPhoneUiState() }

    override fun onCleared() = hideCode()
}

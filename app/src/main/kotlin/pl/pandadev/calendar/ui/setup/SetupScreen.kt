package pl.pandadev.calendar.ui.setup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.ui.common.ScreenLockWarning
import pl.pandadev.calendar.ui.common.problemText
import pl.pandadev.calendar.ui.containerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(onJoin: () -> Unit) {
    val viewModel = containerViewModel { SetupViewModel(it.localStore, it.ids) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val defaultFamilyName = stringResource(R.string.setup_family_name_default)
    val calendarName = stringResource(R.string.default_calendar_name)
    fun Problem?.shown(): Problem? = takeIf { state.showErrors }

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.setup_title)) }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.setup_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ScreenLockWarning()
            NameField(
                value = state.familyName,
                onValueChange = viewModel::onFamilyNameChange,
                label = R.string.setup_family_name,
                problem = state.familyNameProblem.shown(),
                placeholder = defaultFamilyName,
            )
            NameField(state.myName, viewModel::onMyNameChange, R.string.setup_my_name, state.myNameProblem.shown())
            NameField(
                state.partnerName,
                viewModel::onPartnerNameChange,
                R.string.setup_partner_name,
                state.partnerNameProblem.shown(),
            )
            NameField(state.kidName, viewModel::onKidNameChange, R.string.setup_kid_name, state.kidNameProblem.shown())
            Button(
                onClick = { viewModel.create(defaultFamilyName, calendarName) },
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.setup_create))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                text = stringResource(R.string.join_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.join_button))
            }
        }
    }
}

@Composable
private fun NameField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    problem: Problem?,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        placeholder = if (placeholder != null) {
            { Text(placeholder) }
        } else {
            null
        },
        isError = problem != null,
        supportingText = if (problem != null) {
            { Text(problemText(problem)) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
}

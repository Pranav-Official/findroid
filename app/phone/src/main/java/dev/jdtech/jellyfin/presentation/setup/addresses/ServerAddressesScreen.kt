package dev.jdtech.jellyfin.presentation.setup.addresses

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressError
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressesViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerAddressesScreen(
    serverId: String,
    navigateBack: () -> Unit,
    viewModel: ServerAddressesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val fineLocation = Manifest.permission.ACCESS_FINE_LOCATION
    var canReadSsid by remember { mutableStateOf(false) }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            canReadSsid = it[fineLocation] == true
        }

    LifecycleResumeEffect(context) {
        canReadSsid = context.checkSelfPermission(fineLocation) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose {}
    }
    LaunchedEffect(serverId) { viewModel.loadAddresses(serverId) }
    LaunchedEffect(viewModel) { viewModel.saved.collect { navigateBack() } }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(SetupR.string.addresses)) },
                navigationIcon = {
                    IconButton(onClick = navigateBack) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = stringResource(SetupR.string.addresses_back),
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(MaterialTheme.spacings.default),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            val editable = state.loaded && !state.saving
            val addressKeyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)
            OutlinedTextField(
                value = state.mainAddress,
                onValueChange = viewModel::setMainAddress,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(SetupR.string.main_address)) },
                enabled = editable,
                keyboardOptions = addressKeyboard,
                singleLine = true,
            )
            OutlinedTextField(
                value = state.localAddress,
                onValueChange = viewModel::setLocalAddress,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(SetupR.string.local_address_optional)) },
                enabled = editable,
                keyboardOptions = addressKeyboard,
                singleLine = true,
            )
            OutlinedTextField(
                value = state.wifiSsid,
                onValueChange = viewModel::setWifiSsid,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(SetupR.string.local_wifi_name)) },
                enabled = editable,
                singleLine = true,
            )
            Text(
                text = stringResource(SetupR.string.local_address_help),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!canReadSsid && (state.localAddress.isNotBlank() || state.wifiSsid.isNotEmpty())) {
                Text(
                    text = stringResource(SetupR.string.local_wifi_permission_help),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = {
                        permissionLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, fineLocation),
                        )
                    },
                ) {
                    Text(stringResource(SetupR.string.local_wifi_permission))
                }
            }
            state.error?.let { error ->
                Text(
                    text = stringResource(error.messageId),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Button(onClick = { viewModel.saveAddresses(serverId) }, enabled = editable) {
                Text(
                    stringResource(
                        if (state.saving) SetupR.string.addresses_saving
                        else SetupR.string.addresses_save,
                    ),
                )
            }
        }
    }
}

private val ServerAddressError.messageId: Int
    get() =
        when (this) {
            ServerAddressError.INVALID_MAIN -> SetupR.string.main_address_invalid
            ServerAddressError.INVALID_LOCAL -> SetupR.string.local_address_invalid
            ServerAddressError.INCOMPLETE_LOCAL -> SetupR.string.local_address_incomplete
            ServerAddressError.MAIN_SERVER_MISMATCH -> SetupR.string.main_address_mismatch
            ServerAddressError.LOCAL_SERVER_MISMATCH -> SetupR.string.local_address_mismatch
            ServerAddressError.MAIN_UNREACHABLE -> SetupR.string.main_address_unreachable
            ServerAddressError.LOCAL_UNREACHABLE -> SetupR.string.local_address_unreachable
            ServerAddressError.SAVE_FAILED -> SetupR.string.addresses_save_failed
        }

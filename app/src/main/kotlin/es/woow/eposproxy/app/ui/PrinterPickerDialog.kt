// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app.ui

import android.content.Context
import android.hardware.usb.UsbManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import es.woow.eposproxy.app.R
import es.woow.eposproxy.printer.BluetoothPrinter
import es.woow.eposproxy.printer.PrinterConfig
import es.woow.eposproxy.printer.SerialPrinter
import es.woow.eposproxy.printer.UsbCandidate
import es.woow.eposproxy.printer.UsbPrinters

private enum class PickerTab(val label: Int) {
    USB(R.string.tab_usb),
    NETWORK(R.string.tab_tcp),
    BLUETOOTH(R.string.tab_bluetooth),
    BUILT_IN(R.string.tab_internal)
}

/** Diálogo para elegir la impresora. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrinterPickerDialog(
    current: PrinterConfig,
    vendors: List<PrinterConfig.Vendor>,
    revision: Int,
    actions: PlatformActions,
    onDismiss: () -> Unit,
    onSelect: (PrinterConfig) -> Unit
) {
    var tab by remember {
        mutableStateOf(
            when (current) {
                is PrinterConfig.Tcp -> PickerTab.NETWORK
                is PrinterConfig.Bluetooth -> PickerTab.BLUETOOTH
                is PrinterConfig.Serial, is PrinterConfig.Internal -> PickerTab.BUILT_IN
                else -> PickerTab.USB
            }
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_printer)) },
        text = {
            Column {
                // En filas y no en pestañas con desplazamiento: en pantallas estrechas la última quedaba oculta.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PickerTab.entries.forEach {
                        FilterChip(
                            selected = tab == it,
                            onClick = { tab = it },
                            label = { Text(stringResource(it.label)) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (tab) {
                        PickerTab.USB -> UsbTab(current, revision, actions, onSelect)
                        PickerTab.NETWORK -> NetworkTab(current, onSelect)
                        PickerTab.BLUETOOTH -> BluetoothTab(current, revision, actions, onSelect)
                        PickerTab.BUILT_IN -> BuiltInTab(current, vendors, onSelect)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(PrinterConfig.None) }) { Text(stringResource(R.string.printer_remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun UsbTab(current: PrinterConfig, revision: Int, actions: PlatformActions, onSelect: (PrinterConfig) -> Unit) {
    val context = LocalContext.current
    val candidates = remember(revision) {
        (context.getSystemService(Context.USB_SERVICE) as? UsbManager)?.let(UsbPrinters::list).orEmpty()
    }
    // Quien toca un dispositivo sin permiso quiere usarlo: al concederlo se elige solo.
    var requested by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision) {
        candidates.firstOrNull { it.device.deviceName == requested && it.hasPermission }
            ?.let { onSelect(it.toConfig()) }
    }

    @Composable
    fun row(candidate: UsbCandidate) {
        val details = listOfNotNull(
            candidate.id,
            candidate.serial?.let { "SN $it" },
            if (candidate.hasPermission) null else stringResource(R.string.usb_needs_permission)
        )
        ChoiceRow(
            selected = current is PrinterConfig.Usb && candidate.matches(current),
            title = candidate.label,
            details = details.joinToString(" · ")
        ) {
            if (candidate.hasPermission) {
                onSelect(candidate.toConfig())
            } else {
                requested = candidate.device.deviceName
                actions.requestUsbPermission(candidate.device)
            }
        }
    }

    val (recognized, unknown) = candidates.partition { it.recognized }
    if (recognized.isEmpty()) Text(stringResource(R.string.usb_none))
    recognized.forEach { row(it) }
    if (unknown.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.usb_unknown_title), style = MaterialTheme.typography.titleSmall)
        SmallText(stringResource(R.string.usb_unknown_hint))
        unknown.forEach { row(it) }
    }
    Spacer(Modifier.height(4.dp))
    SmallText(stringResource(R.string.usb_hint))
}

@Composable
private fun NetworkTab(current: PrinterConfig, onSelect: (PrinterConfig) -> Unit) {
    val saved = current as? PrinterConfig.Tcp
    var host by remember { mutableStateOf(saved?.host.orEmpty()) }
    var port by remember { mutableStateOf((saved?.port ?: 9100).toString()) }
    OutlinedTextField(
        value = host,
        onValueChange = { host = it.trim() },
        label = { Text(stringResource(R.string.tcp_host)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = port,
        onValueChange = { value -> port = value.filter(Char::isDigit).take(5) },
        label = { Text(stringResource(R.string.port)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
    SmallText(stringResource(R.string.tcp_hint))
    val number = port.toIntOrNull()?.takeIf { it in 1..65535 }
    UseButton(enabled = host.isNotEmpty() && number != null) { onSelect(PrinterConfig.Tcp(host, number ?: 9100)) }
}

@Composable
private fun BluetoothTab(
    current: PrinterConfig,
    revision: Int,
    actions: PlatformActions,
    onSelect: (PrinterConfig) -> Unit
) {
    val context = LocalContext.current
    val granted = remember(revision) { actions.hasBluetoothPermission() }
    LaunchedEffect(Unit) { if (!granted) actions.requestBluetoothPermission() }
    if (!granted) {
        Text(stringResource(R.string.bt_permission))
        return
    }
    val devices = remember(revision) { BluetoothPrinter.pairedDevices(context) }
    if (devices.isEmpty()) Text(stringResource(R.string.bt_none))
    devices.forEach { device ->
        ChoiceRow(
            selected = current is PrinterConfig.Bluetooth && current.address == device.address,
            title = device.name.ifBlank { device.address },
            details = device.address
        ) { onSelect(PrinterConfig.Bluetooth(device.address, device.name)) }
    }
}

@Composable
private fun BuiltInTab(current: PrinterConfig, vendors: List<PrinterConfig.Vendor>, onSelect: (PrinterConfig) -> Unit) {
    if (vendors.isEmpty()) SmallText(stringResource(R.string.internal_none))
    vendors.forEach { vendor ->
        val config = PrinterConfig.Internal(vendor)
        ChoiceRow(
            selected = current == config,
            title = stringResource(R.string.internal_vendor, config.describe())
        ) { onSelect(config) }
    }
    Spacer(Modifier.height(8.dp))
    val ports = remember { SerialPrinter.availablePorts() }
    var path by remember {
        mutableStateOf((current as? PrinterConfig.Serial)?.path ?: ports.firstOrNull().orEmpty())
    }
    ports.forEach { port -> ChoiceRow(selected = path == port, title = port) { path = port } }
    OutlinedTextField(
        value = path,
        onValueChange = { path = it.trim() },
        label = { Text(stringResource(R.string.serial_path)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    SmallText(stringResource(R.string.serial_hint))
    UseButton(enabled = path.startsWith("/dev/")) { onSelect(PrinterConfig.Serial(path)) }
}

@Composable
private fun ChoiceRow(selected: Boolean, title: String, details: String? = null, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title)
            details?.let { SmallText(it) }
        }
    }
}

@Composable
private fun UseButton(enabled: Boolean, onClick: () -> Unit) {
    Spacer(Modifier.height(8.dp))
    Button(enabled = enabled, onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.use_printer))
    }
}

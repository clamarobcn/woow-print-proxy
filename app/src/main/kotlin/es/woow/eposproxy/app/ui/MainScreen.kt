// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import es.woow.eposproxy.app.BuildConfig
import es.woow.eposproxy.app.ProxyController
import es.woow.eposproxy.app.ProxyState
import es.woow.eposproxy.app.R
import es.woow.eposproxy.app.Settings
import es.woow.eposproxy.app.SettingsStore
import es.woow.eposproxy.printer.PrinterConfig
import es.woow.eposproxy.printer.PrinterFactory
import es.woow.eposproxy.server.JournalEntry
import es.woow.eposproxy.server.PrintResult
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pantalla única de la app.
 *
 * @param revision cambia cuando hay que releer permisos y dispositivos.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    store: SettingsStore,
    controller: ProxyController,
    printers: PrinterFactory,
    revision: Int,
    actions: PlatformActions
) {
    val saved by store.settings.collectAsStateWithLifecycle(initialValue = null)
    val settings = saved ?: return
    val state by controller.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var choosingPrinter by remember { mutableStateOf(false) }
    var showingPrivacy by remember { mutableStateOf(false) }

    fun update(change: (Settings) -> Settings) {
        scope.launch { store.update(change) }
    }

    fun show(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                controller.refresh()
                delay(STATUS_REFRESH_MS)
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("${stringResource(R.string.app_name)} · v${BuildConfig.VERSION_NAME}") }) },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ServerSection(settings, state, ::show) { enabled ->
                    update { it.copy(serverEnabled = enabled) }
                    actions.setServiceRunning(enabled)
                }
            }
            item { PrinterSection(settings, state, controller, ::update, ::show) { choosingPrinter = true } }
            item { SettingsSection(settings, state, controller, revision, actions, ::update) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.section_jobs),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = controller::clearJobs) { Text(stringResource(R.string.clear)) }
                }
                if (state.jobs.isEmpty()) SmallText(stringResource(R.string.jobs_empty))
            }
            items(state.jobs.asReversed()) { JournalRow(it) }
            item {
                TextButton(onClick = { showingPrivacy = true }, modifier = Modifier.padding(bottom = 24.dp)) {
                    Text(stringResource(R.string.privacy))
                }
            }
        }
    }

    if (showingPrivacy) {
        AlertDialog(
            onDismissRequest = { showingPrivacy = false },
            title = { Text(stringResource(R.string.privacy)) },
            text = { Text(stringResource(R.string.privacy_text), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { showingPrivacy = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
    if (choosingPrinter) {
        PrinterPickerDialog(
            current = settings.printer,
            vendors = printers.availableVendors,
            revision = revision,
            actions = actions,
            onDismiss = { choosingPrinter = false },
            onSelect = { printer ->
                choosingPrinter = false
                update { it.copy(printer = printer) }
            }
        )
    }
}

@Composable
private fun ServerSection(settings: Settings, state: ProxyState, show: (String) -> Unit, onToggle: (Boolean) -> Unit) =
    Section(stringResource(R.string.section_server)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusIcon(state.running)
            Spacer(Modifier.width(8.dp))
            Text(
                if (state.running) {
                    stringResource(R.string.server_running, state.port)
                } else {
                    stringResource(R.string.server_stopped)
                },
                modifier = Modifier.weight(1f)
            )
            Switch(checked = settings.serverEnabled, onCheckedChange = onToggle)
        }
        state.error?.let { ErrorText(it) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SmallText(stringResource(R.string.address_hint))
        val hosts = listOf("127.0.0.1") + if (settings.bindAll) state.localAddresses else emptyList()
        hosts.forEach { AddressRow("$it:${settings.port}", show) }
        if (settings.httpsEnabled) hosts.forEach { AddressRow("https://$it:${settings.httpsPort}", show) }
        SmallText(stringResource(R.string.odoo_hint))
    }

@Composable
private fun PrinterSection(
    settings: Settings,
    state: ProxyState,
    controller: ProxyController,
    update: ((Settings) -> Settings) -> Unit,
    show: (String) -> Unit,
    onChoose: () -> Unit
) = Section(stringResource(R.string.section_printer)) {
    val configured = settings.printer != PrinterConfig.None
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_stat_print), contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                settings.printer.describe().ifEmpty { stringResource(R.string.printer_none) },
                fontWeight = FontWeight.SemiBold
            )
            SmallText(if (configured) printerStatus(state) else stringResource(R.string.printer_none_hint))
        }
        TextButton(onClick = onChoose) { Text(stringResource(R.string.choose)) }
    }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.paper_width), style = MaterialTheme.typography.labelMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        PAPER_WIDTHS.forEachIndexed { index, width ->
            SegmentedButton(
                selected = settings.paperWidthMm == width,
                onClick = { update { it.copy(paperWidthMm = width) } },
                shape = SegmentedButtonDefaults.itemShape(index, PAPER_WIDTHS.size)
            ) { Text("$width mm") }
        }
    }
    Spacer(Modifier.height(8.dp))

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    fun run(success: Int, job: suspend () -> PrintResult) {
        busy = true
        scope.launch {
            val error = when (val result = job()) {
                PrintResult.Printed -> null
                PrintResult.QueueFull -> "TooManyRequests"
                is PrintResult.Failed -> result.reason
            }
            show(if (error == null) context.getString(success) else context.getString(R.string.test_failed, error))
            busy = false
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            enabled = configured && !busy,
            onClick = { run(R.string.test_ok) { controller.testPrint(settings.paperWidthMm) } },
            modifier = Modifier.weight(1f)
        ) { Text(stringResource(R.string.test_print)) }
        FilledTonalButton(
            enabled = configured && !busy,
            onClick = { run(R.string.drawer_ok, controller::openDrawer) },
            modifier = Modifier.weight(1f)
        ) { Text(stringResource(R.string.open_drawer)) }
    }
}

@Composable
private fun printerStatus(state: ProxyState): String {
    val status = state.printerStatus ?: return stringResource(R.string.printer_idle)
    return listOfNotNull(
        stringResource(R.string.printer_online),
        if (status.paperOut) stringResource(R.string.printer_paper_out) else null,
        if (status.coverOpen) stringResource(R.string.printer_cover_open) else null
    ).joinToString(" · ")
}

@Composable
private fun SettingsSection(
    settings: Settings,
    state: ProxyState,
    controller: ProxyController,
    revision: Int,
    actions: PlatformActions,
    update: ((Settings) -> Settings) -> Unit
) = Section(stringResource(R.string.section_settings)) {
    PortField(settings.port) { port -> update { it.copy(port = port) } }
    SwitchRow(stringResource(R.string.bind_all), stringResource(R.string.bind_all_desc), settings.bindAll) { on ->
        update { it.copy(bindAll = on) }
    }
    SwitchRow(stringResource(R.string.autostart), stringResource(R.string.autostart_desc), settings.autostart) { on ->
        update { it.copy(autostart = on) }
    }
    SwitchRow(
        stringResource(R.string.debug_log),
        stringResource(R.string.debug_log_desc, controller.logDirectory.path),
        settings.debugLog
    ) { on -> update { it.copy(debugLog = on) } }
    SwitchRow(
        stringResource(R.string.https),
        stringResource(R.string.https_desc, settings.httpsPort),
        settings.httpsEnabled
    ) { on -> update { it.copy(httpsEnabled = on) } }
    if (settings.httpsEnabled) {
        val context = LocalContext.current
        SmallText(
            if (state.httpsPort > 0) {
                stringResource(R.string.https_running, state.httpsPort)
            } else {
                stringResource(R.string.server_stopped)
            }
        )
        OutlinedButton(
            enabled = state.httpsPort > 0,
            onClick = { shareAuthorityCertificate(context, controller) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.https_export)) }
        SmallText(stringResource(R.string.https_export_hint))
    }
    val exempt = remember(revision) { actions.isExemptFromBatteryOptimization() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.battery))
            SmallText(stringResource(if (exempt) R.string.battery_ok else R.string.battery_desc))
        }
        if (!exempt) {
            OutlinedButton(onClick = actions::openBatterySettings) {
                Text(stringResource(R.string.battery_button))
            }
        }
    }
}

@Composable
private fun PortField(current: Int, onApply: (Int) -> Unit) {
    var text by remember(current) { mutableStateOf(current.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { value -> text = value.filter(Char::isDigit).take(5) },
        label = { Text(stringResource(R.string.port)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = {
            val port = text.toIntOrNull()
            if (port != null && port != current && port in SettingsStore.VALID_PORTS) {
                TextButton(onClick = { onApply(port) }) { Text(stringResource(R.string.apply)) }
            }
        }
    )
}

@Composable
private fun JournalRow(entry: JournalEntry) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        StatusIcon(entry.success)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            val time = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(entry.timeMs))
            val result = if (entry.success) stringResource(R.string.job_ok) else entry.code
            SmallText(
                listOfNotNull(
                    time,
                    "${entry.bytes} B",
                    "${entry.durationMs} ms",
                    if (entry.raw) "ZPL" else null
                ).joinToString(" · ")
            )
            SmallText(listOf(result, entry.origin, entry.remoteAddress).filter(String::isNotEmpty).joinToString(" · "))
            if (entry.error.isNotEmpty()) ErrorText(entry.error)
        }
    }
    HorizontalDivider()
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun StatusIcon(ok: Boolean) = Icon(
    if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
    contentDescription = null,
    tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
)

@Composable
internal fun SmallText(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)

@Composable
private fun ErrorText(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

@Composable
private fun AddressRow(address: String, show: (String) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            address,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(address, address))
                show(context.getString(R.string.copied))
            }
        ) { Text(stringResource(R.string.copy)) }
    }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title)
            SmallText(description)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Solo comparte el certificado público; la clave de la CA no sale de la app. */
private fun shareAuthorityCertificate(context: Context, controller: ProxyController) {
    val file = controller.authorityCertificate ?: return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/x-x509-ca-cert")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_ca))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    try {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.https_export)))
    } catch (_: ActivityNotFoundException) {
        // Terminales recortados sin ninguna app para compartir.
    }
}

private const val STATUS_REFRESH_MS = 3_000L
private val PAPER_WIDTHS = listOf(58, 80)

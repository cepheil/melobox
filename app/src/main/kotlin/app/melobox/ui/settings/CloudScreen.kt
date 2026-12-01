package app.melobox.ui.settings

import androidx.compose.foundation.layout.imePadding
import app.melobox.ui.common.scrollEndPadding
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.cloud.R2Config
import app.melobox.cloud.PastedValue
import app.melobox.cloud.R2Endpoint
import app.melobox.cloud.R2Invite
import app.melobox.cloud.S3Client
import app.melobox.cloud.S3Exception
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Outcome of the connection check, shown under the button. */
private sealed interface CheckResult {
    data class Ok(val hasFiles: Boolean) : CheckResult
    data class Failed(val message: Int, val detail: String? = null) : CheckResult
}

/** Settings → Cloud: connect a Cloudflare R2 bucket with a read-only key. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.cloudAccount
    val saved by remember { store.config }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    var address by rememberSaveable { mutableStateOf("") }
    var bucket by rememberSaveable { mutableStateOf("") }
    var accessKey by rememberSaveable { mutableStateOf("") }
    // The secret is never saved in UI state: it would survive in the saved-instance bundle.
    var secret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CheckResult?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    var pasteNote by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    // Prefill the form from the saved account (except the secret) when editing it.
    LaunchedEffect(saved, editing) {
        saved?.takeIf { editing && address.isEmpty() }?.let {
            address = it.endpoint
            bucket = it.bucket
            accessKey = it.accessKey
        }
    }

    suspend fun check(cfg: R2Config): CheckResult = try {
        val page = S3Client(cfg, container.httpTransport).list(maxKeys = 1)
        CheckResult.Ok(page.objects.isNotEmpty())
    } catch (e: CancellationException) {
        throw e
    } catch (e: S3Exception) {
        when {
            e.isAuth -> CheckResult.Failed(R.string.cloud_err_auth)
            e.isNoSuchBucket -> CheckResult.Failed(R.string.cloud_err_bucket)
            else -> CheckResult.Failed(R.string.cloud_err_other, e.message)
        }
    } catch (e: IOException) {
        CheckResult.Failed(R.string.cloud_err_network, e.message)
    } catch (e: Exception) {
        CheckResult.Failed(R.string.cloud_err_other, e.message ?: e.javaClass.simpleName)
    }

    /** Checks [cfg] and, when it works, saves it and fills the library. */
    suspend fun connect(cfg: R2Config) {
        checking = true
        result = check(cfg)
        if (result is CheckResult.Ok) {
            store.save(cfg)
            secret = ""
            editing = false
            address = ""; bucket = ""; accessKey = ""
            // Fill the library right away: the user is waiting to see the music.
            container.cloud.refresh()
        }
        checking = false
    }

    fun useInvite(invite: R2Invite) {
        address = invite.config.endpoint
        bucket = invite.config.bucket
        accessKey = invite.config.accessKey
        secret = invite.config.secretKey
        scope.launch { connect(invite.config) }
    }

    val notOurs = stringResource(R.string.cloud_scan_not_ours)
    if (scanning) {
        QrScanner(
            message = scanMessage,
            onCode = { text ->
                val invite = R2Invite.decode(text)
                if (invite == null) {
                    scanMessage = notOurs
                    false
                } else {
                    scanning = false
                    scanMessage = null
                    useInvite(invite)
                    true
                }
            },
            onClose = { scanning = false; scanMessage = null },
        )
        return
    }

    val pasteLabels = PasteLabels(
        address = stringResource(R.string.cloud_address),
        addressAndBucket = stringResource(R.string.cloud_address) + " + " + stringResource(R.string.cloud_bucket),
        bucket = stringResource(R.string.cloud_bucket),
        accessKey = stringResource(R.string.cloud_access_key),
        secret = stringResource(R.string.cloud_secret),
        all = stringResource(R.string.cloud_paste_all),
    )
    val pastedFmt = stringResource(R.string.cloud_pasted)
    val pastedClearedFmt = stringResource(R.string.cloud_pasted_cleared)
    val pasteEmpty = stringResource(R.string.cloud_paste_empty)
    val pasteUnknown = stringResource(R.string.cloud_paste_unknown)
    val pasteToken = stringResource(R.string.cloud_paste_token)

    fun paste() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (text.isNullOrBlank()) { pasteNote = pasteEmpty; return }
        var secretPasted = false
        val what: String? = when (val v = PastedValue.classify(text)) {
            is PastedValue.Invite -> { secretPasted = true; useInvite(v.invite); pasteLabels.all }
            is PastedValue.Address -> {
                address = v.parsed.endpoint
                v.parsed.bucket?.let { bucket = it }
                if (v.parsed.bucket != null) pasteLabels.addressAndBucket else pasteLabels.address
            }
            // An Access Key ID and an account ID look the same: fill the key first, it's the usual order.
            is PastedValue.Hex32 -> if (accessKey.isNotEmpty() && R2Endpoint.parse(address) == null) {
                address = v.value; pasteLabels.address
            } else {
                accessKey = v.value; pasteLabels.accessKey
            }
            is PastedValue.Secret -> { secret = v.value; secretPasted = true; pasteLabels.secret }
            is PastedValue.Bucket -> { bucket = v.value; pasteLabels.bucket }
            PastedValue.ApiToken -> { pasteNote = pasteToken; null }
            PastedValue.Unknown -> { pasteNote = pasteUnknown; null }
        }
        if (what == null) return
        // A secret left in the clipboard can be read by other apps later: don't keep it there.
        if (secretPasted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { clipboard?.clearPrimaryClip() }
            pasteNote = pastedClearedFmt.format(what)
        } else {
            pasteNote = pastedFmt.format(what)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.cloud_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) } },
        )
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = scrollEndPadding())) {
            val connected = saved
            if (connected != null && !editing) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.cloud_connected), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.cloud_bucket_value, connected.bucket), style = MaterialTheme.typography.bodyMedium)
                        Text(runCatching { URI(connected.endpoint).host }.getOrDefault(connected.endpoint), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.cloud_key_value, connected.accessKey.take(6) + "…"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { checking = true; result = check(connected); checking = false } }, enabled = !checking) {
                        Text(stringResource(R.string.cloud_check))
                    }
                    OutlinedButton(onClick = { editing = true; result = null }) { Text(stringResource(R.string.cloud_change)) }
                    TextButton(onClick = { scope.launch { container.cloud.disconnect(); result = null } }) { Text(stringResource(R.string.cloud_disconnect)) }
                }
                CloudLibrarySection(container)
            } else {
                Text(stringResource(R.string.cloud_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showHelp = !showHelp }) {
                    Text(stringResource(if (showHelp) R.string.cloud_help_hide else R.string.cloud_help_show))
                }
                if (showHelp) {
                    Text(stringResource(R.string.cloud_help), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
                }

                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.cloud_qr_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.cloud_qr_sub), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { result = null; scanning = true }, enabled = !checking) {
                            Icon(painterResource(R.drawable.ic_qr_scanner), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.cloud_scan))
                        }
                    }
                }
                Text(
                    stringResource(R.string.cloud_manual),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                )
                Text(stringResource(R.string.cloud_paste_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = ::paste, modifier = Modifier.padding(vertical = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_paste), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cloud_paste))
                }
                pasteNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

                OutlinedTextField(
                    value = address,
                    onValueChange = { v ->
                        address = v
                        // Pasting the bucket's S3 URL fills the bucket field too.
                        R2Endpoint.parse(v)?.bucket?.let { if (bucket.isEmpty()) bucket = it }
                    },
                    label = { Text(stringResource(R.string.cloud_address)) },
                    supportingText = { Text(stringResource(R.string.cloud_address_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(bucket, { bucket = it.trim() }, label = { Text(stringResource(R.string.cloud_bucket)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(accessKey, { accessKey = it.trim() }, label = { Text(stringResource(R.string.cloud_access_key)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it.trim() },
                    label = { Text(stringResource(R.string.cloud_secret)) },
                    singleLine = true,
                    visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { TextButton(onClick = { showSecret = !showSecret }) { Text(stringResource(if (showSecret) R.string.cloud_hide else R.string.cloud_show)) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.cloud_readonly_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                val parsed = R2Endpoint.parse(address)
                val ready = parsed != null && bucket.isNotBlank() && accessKey.isNotBlank() && secret.isNotBlank()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = ready && !checking,
                        onClick = {
                            val cfg = R2Config(parsed!!.endpoint, bucket, accessKey, secret)
                            scope.launch { connect(cfg) }
                        },
                    ) { Text(stringResource(R.string.cloud_check_save)) }
                    if (editing) TextButton(onClick = { editing = false; result = null }) { Text(stringResource(R.string.cancel)) }
                }
                if (address.isNotBlank() && parsed == null) {
                    Text(stringResource(R.string.cloud_err_address), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(Modifier.height(12.dp))
            if (checking) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.cloud_checking))
                }
            }
            when (val r = result) {
                is CheckResult.Ok -> Text(
                    stringResource(if (r.hasFiles) R.string.cloud_ok_files else R.string.cloud_ok_empty),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyLarge,
                )
                is CheckResult.Failed -> Column {
                    Text(stringResource(r.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
                    r.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                null -> Unit
            }
        }
    }
}

/** Field names for the "Pasted: …" note, resolved once per composition. */
private class PasteLabels(val address: String, val addressAndBucket: String, val bucket: String, val accessKey: String, val secret: String, val all: String)

/** The Settings row that leads here. */
@Composable
fun CloudSettingsRow(container: AppContainer, onOpen: () -> Unit) {
    val saved by remember { container.cloudAccount.config }.collectAsState(initial = null)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_cloud), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.cloud_r2), style = MaterialTheme.typography.bodyLarge)
            Text(
                saved?.let { stringResource(R.string.cloud_row_connected, it.bucket) } ?: stringResource(R.string.cloud_row_not_connected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

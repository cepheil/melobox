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
import app.melobox.cloud.S3Endpoints
import app.melobox.cloud.DriveLink
import app.melobox.cloud.R2Invite
import app.melobox.cloud.CollectionInvite
import app.melobox.cloud.StorageLink
import app.melobox.data.cloud.CloudScanState
import app.melobox.ui.common.CollectionBadgeDot
import app.melobox.ui.common.CollectionBadges
import app.melobox.ui.common.displayName
import app.melobox.ui.common.kindName
import app.melobox.ui.common.label
import androidx.compose.material3.AlertDialog
import java.text.DateFormat
import java.util.Date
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

/**
 * Settings → Cloud: the connected collections (the phone's own and other people's), and adding
 * one by its QR code, by pasting it, or a bucket by hand.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudScreen(container: AppContainer, onBack: () -> Unit) {
    val collections by container.cloud.collections.collectAsState()
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable { mutableStateOf(false) }
    var asking by remember { mutableStateOf<CollectionInvite?>(null) }

    var address by rememberSaveable { mutableStateOf("") }
    var bucket by rememberSaveable { mutableStateOf("") }
    var accessKey by rememberSaveable { mutableStateOf("") }
    // The secret is never saved in UI state: it would survive in the saved-instance bundle.
    var secret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CheckResult?>(null) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    var pasteNote by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    suspend fun check(link: StorageLink): CheckResult = try {
        CheckResult.Ok(container.cloud.readerFor(link).probe())
    } catch (e: CancellationException) {
        throw e
    } catch (e: S3Exception) {
        when {
            e.isAuth -> CheckResult.Failed(if (link is StorageLink.Drive) R.string.cloud_err_drive_auth else R.string.cloud_err_auth)
            e.isNoSuchBucket -> CheckResult.Failed(R.string.cloud_err_bucket)
            else -> CheckResult.Failed(R.string.cloud_err_other, e.message)
        }
    } catch (e: IOException) {
        CheckResult.Failed(R.string.cloud_err_network, e.message)
    } catch (e: Exception) {
        CheckResult.Failed(R.string.cloud_err_other, e.message ?: e.javaClass.simpleName)
    }

    /** Checks every storage of [invite] and, when they all work, saves it and fills the library. */
    suspend fun connect(invite: CollectionInvite) {
        checking = true
        var outcome: CheckResult = CheckResult.Ok(false)
        for (link in invite.storages) {
            when (val r = check(link)) {
                is CheckResult.Ok -> if (r.hasFiles) outcome = r
                is CheckResult.Failed -> { outcome = r.copy(detail = listOfNotNull(link.label(), r.detail).joinToString(" · ")); break }
            }
        }
        result = outcome
        if (outcome is CheckResult.Ok) {
            secret = ""
            adding = false
            address = ""; bucket = ""; accessKey = ""
            // Fills the library right away: the user is waiting to see the music.
            container.cloud.add(invite)
        }
        checking = false
    }

    fun use(invite: CollectionInvite) {
        scope.launch { connect(invite) }
    }

    fun useInvite(invite: R2Invite) {
        address = invite.config.endpoint
        bucket = invite.config.bucket
        accessKey = invite.config.accessKey
        secret = invite.config.secretKey
        CollectionInvite.decode(invite.encode())?.let(::use)
    }

    val notOurs = stringResource(R.string.cloud_scan_not_ours)
    if (scanning) {
        QrScanner(
            message = scanMessage,
            onCode = { text ->
                val invite = CollectionInvite.decode(text)
                if (invite == null) {
                    scanMessage = notOurs
                    false
                } else {
                    scanning = false
                    scanMessage = null
                    use(invite)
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
        // The whole line copied from Melobox for Windows: a collection or a drive.
        (if (R2Invite.looksLikeInvite(text)) null else CollectionInvite.decode(text))?.let { invite ->
            use(invite)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { clipboard?.clearPrimaryClip() }
            pasteNote = pastedClearedFmt.format(pasteLabels.all)
            return
        }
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
            if (collections.isNotEmpty() && !adding) {
                CollectionList(container, collections, onDisconnect = { asking = it })
                Text(
                    stringResource(R.string.cloud_collections_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { result = null; scanning = true }, enabled = !checking) {
                        Icon(painterResource(R.drawable.ic_qr_scanner), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.cloud_add_qr))
                    }
                    TextButton(onClick = { result = null; adding = true }) { Text(stringResource(R.string.cloud_add_other)) }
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
                        Text(stringResource(R.string.cloud_drives_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    supportingText = {
                        // Which storage the address is, so a B2 or Yandex user sees it was understood.
                        val provider = R2Endpoint.parse(address)?.endpoint?.let(S3Endpoints::provider)
                        if (provider != null) {
                            Text(stringResource(R.string.cloud_provider, provider, S3Endpoints.region(R2Endpoint.parse(address)!!.endpoint)))
                        } else {
                            Text(stringResource(R.string.cloud_address_hint))
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    bucket, { bucket = it.trim() }, label = { Text(stringResource(R.string.cloud_bucket)) },
                    supportingText = { Text(stringResource(R.string.cloud_bucket_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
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
                            CollectionInvite.decode(R2Invite(cfg).encode())?.let(::use)
                        },
                    ) { Text(stringResource(R.string.cloud_check_save)) }
                    if (adding) TextButton(onClick = { adding = false; result = null }) { Text(stringResource(R.string.cancel)) }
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
    asking?.let { c ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(R.string.cloud_collection_off_ask, c.displayName())) },
            text = { Text(stringResource(R.string.cloud_collection_off_note)) },
            confirmButton = {
                TextButton(onClick = { asking = null; scope.launch { container.cloud.remove(c.id); result = null } }) {
                    Text(stringResource(R.string.cloud_disconnect))
                }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** A card per connected collection: its badge, name, storages, tracks, copies and problems. */
@Composable
private fun CollectionList(container: AppContainer, collections: List<CollectionInvite>, onDisconnect: (CollectionInvite) -> Unit) {
    val counts by remember { container.database.trackDao().observeCloudCountsByStore() }.collectAsState(initial = emptyList())
    val state by container.cloud.scanner.state.collectAsState()
    val report = (state as? CloudScanState.Done)?.report
    val badges = remember(collections) { CollectionBadges(collections) }
    val byStore = counts.associate { it.store to it.tracks }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in collections) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        badges.forCollectionOf(c)?.let { CollectionBadgeDot(it, size = 24.dp) }
                        Text(c.displayName(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onDisconnect(c) }) { Text(stringResource(R.string.cloud_disconnect)) }
                    }
                    for (st in c.storages) {
                        val failed = report?.failed?.get(st.id)
                        Text(
                            buildString {
                                append(st.kindName()).append(" · ").append(st.label())
                                if (st.id == c.main && c.storages.size > 1) append(" ★")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (failed != null) {
                            val msg = when {
                                failed is S3Exception && failed.isAuth ->
                                    if (st is StorageLink.Drive) R.string.cloud_err_drive_auth else R.string.cloud_err_auth
                                failed is S3Exception && failed.isNoSuchBucket -> R.string.cloud_err_bucket
                                failed is IOException -> R.string.cloud_err_network
                                else -> R.string.cloud_err_other
                            }
                            Text(stringResource(msg), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        val yd = (st as? StorageLink.Drive)?.link as? DriveLink.YandexDisk
                        if (yd != null && yd.expiresEpochSec > 0) {
                            val until = DateFormat.getDateInstance(DateFormat.LONG).format(Date(yd.expiresEpochSec * 1000))
                            Text(stringResource(R.string.cloud_token_until, until), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        stringResource(R.string.cloud_scan_tracks, c.storages.sumOf { byStore[it.id] ?: 0 }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    report?.copies?.get(c.id)?.takeIf { it > 0 }?.let { n ->
                        Text(stringResource(R.string.cloud_collection_copies, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
    }
}

/** Field names for the "Pasted: …" note, resolved once per composition. */
private class PasteLabels(val address: String, val addressAndBucket: String, val bucket: String, val accessKey: String, val secret: String, val all: String)

/** The Settings row that leads here. */
@Composable
fun CloudSettingsRow(container: AppContainer, onOpen: () -> Unit) {
    val collections by container.cloud.collections.collectAsState()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_cloud), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.cloud_r2), style = MaterialTheme.typography.bodyLarge)
            Text(
                if (collections.isEmpty()) stringResource(R.string.cloud_row_not_connected)
                else stringResource(R.string.cloud_row_connected, collections.joinToString(", ") { it.displayName() }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

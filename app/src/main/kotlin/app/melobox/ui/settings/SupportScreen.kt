package app.melobox.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.melobox.Distribution
import app.melobox.R
import app.melobox.SupportLinks
import app.melobox.ui.common.scrollEndPadding

/** Ko-fi's own button colors (the site uses the same). */
private val KofiBlue = Color(0xFF72A4F2)
private val KofiInk = Color(0xFF0D1B33)

/**
 * Settings → Support Melobox: Ko-fi, wallet addresses, free ways to help. Full build only
 * ([Distribution.support] is null in the Play build, and the settings row is hidden there).
 * No QR codes: a phone can't scan its own screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportScreen(onBack: () -> Unit) {
    val links = Distribution.support ?: return
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.support_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) } },
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = scrollEndPadding())) {
            Text(
                stringResource(R.string.support_lead),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Column(Modifier.padding(16.dp)) {
                Button(
                    onClick = { context.openUrl(links.kofiUrl) },
                    colors = ButtonDefaults.buttonColors(containerColor = KofiBlue, contentColor = KofiInk),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_coffee), null, Modifier.size(20.dp))
                    Text(stringResource(R.string.support_kofi), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    stringResource(R.string.support_kofi_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            GroupTitle(stringResource(R.string.support_crypto))
            Text(
                stringResource(R.string.support_crypto_warn),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            links.wallets.forEach { WalletCard(it) }

            GroupTitle(stringResource(R.string.support_free))
            links.githubUrl?.let { url ->
                SettingsRow(R.drawable.ic_star, stringResource(R.string.support_star), stringResource(R.string.support_star_sub), { context.openUrl(url) })
            }
            SettingsRow(R.drawable.ic_share, stringResource(R.string.share_app), stringResource(R.string.share_app_sub), { context.shareApp() })
            SettingsRow(R.drawable.ic_mail, stringResource(R.string.support_mail), SUPPORT_EMAIL, { context.writeEmail() })
        }
    }
}

@Composable
private fun WalletCard(w: SupportLinks.Wallet) {
    val context = LocalContext.current
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(w.coin, style = MaterialTheme.typography.titleMedium)
                Text(w.network, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SelectionContainer {
                Text(w.address, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { context.copyAddress(w.address) }) {
                    Icon(painterResource(R.drawable.ic_copy), null, Modifier.size(18.dp))
                    Text(stringResource(R.string.support_copy), Modifier.padding(start = 8.dp))
                }
                w.uriScheme?.let { scheme ->
                    TextButton(onClick = { context.openWallet("$scheme:${w.address}") }) {
                        Icon(painterResource(R.drawable.ic_open_in_new), null, Modifier.size(18.dp))
                        Text(stringResource(R.string.support_open_wallet), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

private const val SUPPORT_EMAIL = "support@melobox.app"

private fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.support_no_browser, Toast.LENGTH_SHORT).show()
    }
}

private fun Context.openWallet(uri: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.support_no_wallet, Toast.LENGTH_LONG).show()
    }
}

private fun Context.copyAddress(address: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("address", address))
    // Android 13+ confirms copying itself.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.support_copied, Toast.LENGTH_SHORT).show()
}

private fun Context.writeEmail() {
    try {
        startActivity(Intent(Intent.ACTION_SENDTO, "mailto:$SUPPORT_EMAIL".toUri()))
    } catch (_: ActivityNotFoundException) {
        copyAddress(SUPPORT_EMAIL)
    }
}

/** System share sheet with a short pitch and the link for this build (site or Play). */
fun Context.shareApp() {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, getString(R.string.share_app_text, Distribution.SHARE_URL))
    startActivity(Intent.createChooser(send, getString(R.string.share_app)))
}

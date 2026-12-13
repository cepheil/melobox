package app.melobox.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.melobox.AppContainer
import app.melobox.R
import kotlinx.coroutines.launch

/**
 * "Melobox 0.2.0 is available · Download · ×" above the mini player (full build only: elsewhere
 * [AppContainer.updates] is null). Download opens the APK in the browser; Android then offers to
 * install it over this version.
 */
@Composable
fun UpdateBar(container: AppContainer) {
    val updates = container.updates ?: return
    val release by updates.available.collectAsState(initial = null)
    val r = release ?: return
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
            Text(
                stringResource(R.string.update_available, r.version),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            TextButton(onClick = { context.openLink(r.apkUrl ?: r.pageUrl) }) {
                Text(stringResource(R.string.update_download), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            IconButton(onClick = { container.appScope.launch { updates.dismiss(r.version) } }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.update_hide), Modifier.size(18.dp))
            }
        }
    }
}

fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.support_no_browser, Toast.LENGTH_SHORT).show()
    }
}

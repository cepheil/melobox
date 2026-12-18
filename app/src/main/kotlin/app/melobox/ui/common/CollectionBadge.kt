package app.melobox.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.melobox.R
import app.melobox.cloud.CollectionInvite
import app.melobox.cloud.S3Endpoints
import app.melobox.cloud.StorageLink
import app.melobox.data.cloud.CloudKeys

/** A collection as the phone names it: its own name, or its first storage's bucket or account. */
fun CollectionInvite.displayName(): String = name ?: storages.firstOrNull()?.label() ?: id

fun StorageLink.label(): String = when (this) {
    is StorageLink.S3 -> config.bucket
    is StorageLink.Drive -> link.account
}

/** Which service a storage is, for lists: "Backblaze B2", "Yandex Disk"… */
@Composable
fun StorageLink.kindName(): String = when (this) {
    is StorageLink.S3 -> S3Endpoints.provider(config.endpoint) ?: "S3"
    is StorageLink.Drive -> stringResource(
        when (link) {
            is app.melobox.cloud.DriveLink.YandexDisk -> R.string.cloud_drive_yadisk
            is app.melobox.cloud.DriveLink.GoogleDrive -> R.string.cloud_drive_gdrive
            is app.melobox.cloud.DriveLink.OneDrive -> R.string.cloud_drive_onedrive
        },
    )
}

/** Someone else's collection: the first letter of its name on a colour of its own. */
@Immutable
data class Badge(val letter: String, val color: Color, val name: String)

/**
 * Badges of the connected collections. The first collection is the phone's own and has none:
 * only music from other people's collections (family access) is marked.
 */
@Immutable
class CollectionBadges(collections: List<CollectionInvite> = emptyList()) {
    private val byCollection: Map<String, Badge> = collections.drop(1).associate { c ->
        val name = c.displayName()
        c.id to Badge(name.trim().take(1).uppercase().ifEmpty { "?" }, COLORS[Math.floorMod(c.id.hashCode(), COLORS.size)], name)
    }
    private val byStore: Map<String, Badge> =
        collections.flatMap { c -> c.storages.mapNotNull { s -> byCollection[c.id]?.let { s.id to it } } }.toMap()

    fun forCollection(id: String): Badge? = byCollection[id]

    /** For a track: by the storage in front of its cloud key. */
    fun forKey(cloudKey: String?): Badge? = cloudKey?.let { byStore[CloudKeys.store(it)] }

    fun forCollectionOf(c: CollectionInvite): Badge? = byCollection[c.id]

    private companion object {
        val COLORS = listOf(
            Color(0xFFC2185B), Color(0xFF1976D2), Color(0xFF388E3C), Color(0xFFF57C00),
            Color(0xFF7B1FA2), Color(0xFF00838F), Color(0xFF5D4037), Color(0xFF455A64),
        )
    }
}

@Composable
fun CollectionBadgeDot(badge: Badge, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val cd = stringResource(R.string.cd_collection_badge, badge.name)
    Box(
        modifier.size(size).background(badge.color, CircleShape).semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Text(badge.letter, color = Color.White, fontSize = (size.value * 0.55f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

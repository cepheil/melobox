package app.melobox.ui

import app.melobox.ui.explore.CatalogAlbumScreen
import app.melobox.ui.common.CollectionBadges
import app.melobox.ui.common.HiddenCopies
import app.melobox.ui.common.UpdateBar
import androidx.compose.ui.unit.sp
import app.melobox.ui.common.Wordmark
import app.melobox.ui.settings.StorageScreen
import app.melobox.ui.settings.SupportScreen
import app.melobox.ui.common.MissingFiles
import app.melobox.ui.common.QualityDialog
import app.melobox.ui.common.QualityPrompt
import app.melobox.ui.common.LocalTrackMarks
import app.melobox.ui.common.TrackMarks
import app.melobox.ui.downloads.DownloadsScreen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import app.melobox.ui.common.Dislikes
import app.melobox.ui.common.LocalBottomBarPadding
import app.melobox.ui.common.TrackMenuById
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.ui.library.AlbumScreen
import app.melobox.ui.library.ArtistScreen
import app.melobox.ui.library.LibraryScreen
import app.melobox.ui.theme.Appearance
import app.melobox.ui.library.PlaylistScreen
import app.melobox.ui.library.CloudPlaylistScreen
import app.melobox.ui.player.MiniPlayer
import app.melobox.ui.player.PlayerScreen
import app.melobox.ui.explore.ExploreScreen
import app.melobox.ui.settings.FoldersScreen
import app.melobox.ui.settings.SettingsScreen
import app.melobox.ui.settings.SoundScreen
import app.melobox.ui.settings.CloudScreen
import kotlinx.coroutines.launch

/** Gates the app: music permission → first-launch folder step → main UI. */
@Composable
fun MeloboxRoot(container: AppContainer, onReady: () -> Unit = {}) {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    // null until loaded, so returning users never see the setup step flash.
    val setupDone by remember { container.librarySettings.folderSetupDone }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    LaunchedEffect(granted) {
        if (granted) {
            container.player.connect()
            container.libraryRefresher.rescan()
            container.mediaStoreWatcher.start()
        }
    }

    // Everything needed for the first frame is known once the setup flag has loaded.
    if (!granted || setupDone != null) LaunchedEffect(Unit) { onReady() }

    when {
        !granted -> PermissionScreen { launcher.launch(permission) }
        setupDone == null -> Box(Modifier.fillMaxSize())
        setupDone == false -> Box(Modifier.safeDrawingPadding()) {
            FoldersScreen(container, setupMode = true, onBack = {}, onDone = {
                scope.launch { container.librarySettings.markFolderSetupDone() }
            })
        }
        else -> MainScreen(container)
    }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
        Wordmark(Modifier.padding(top = 48.dp), size = 40.sp)
        Text(
            stringResource(R.string.tagline),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )
        Text(stringResource(R.string.permission_rationale), style = MaterialTheme.typography.bodyLarge)
        Box(Modifier.weight(1f))
        Button(onClick = onGrant, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(R.string.permission_grant), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun MainScreen(container: AppContainer) {
    val nav = rememberNavigator()
    val screens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val appearance = container.appearance.collectAsState().value ?: Appearance()
    // Demo build: screens opened by adb for screenshots (no-op otherwise).
    // Full build: once a day, is there a newer release? (App scope: a screen change mustn't cut it.)
    LaunchedEffect(Unit) { container.updates?.let { u -> container.appScope.launch { u.checkIfDue() } } }
    LaunchedEffect(Unit) {
        DemoShots.request.collect { shot -> if (shot != null) { DemoShots.navigate(shot, nav, container); DemoShots.request.value = null } }
    }
    val activity = LocalActivity.current
    BackHandler { if (!nav.pop()) activity?.finish() }

    if (nav.current == Route.Player) {
        PlayerScreen(container, nav, onClose = { nav.pop() }, onOpenSound = { nav.push(Route.Sound) })
        return
    }

    val glass = appearance.glass
    var miniMenuFor by remember { mutableStateOf<Long?>(null) }
    miniMenuFor?.let { TrackMenuById(container, nav, it, onDismiss = { miniMenuFor = null }) }
    val haze = rememberHazeState()
    val tint = MaterialTheme.colorScheme.surface
    val glassStyle = remember(tint) {
        HazeBlurStyle {
            // The list draws no background of its own (the window's Surface is outside the haze
            // source), so the captured layer is transparent between the glyphs. Without an opaque
            // base the blurred copy sits on top of the sharp text instead of hiding it.
            backgroundColor(tint)
            blurRadius(28.dp)
            noiseFactor(0.06f)
            colorEffects(listOf(HazeColorEffect.tint(tint.copy(alpha = 0.62f))))
            // Android 11 and older have no blur: a nearly opaque tint keeps text readable.
            fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = 0.92f)))
        }
    }

    Scaffold(
        // Each screen's TopAppBar handles the status bar; the scaffold must not add it twice.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            // NavigationBar keeps clear of the system buttons itself; without it, this column must.
            Column(
                Modifier
                    .then(if (glass) Modifier.hazeBlur(HazeInput.Sources(haze), glassStyle) else Modifier)
                    .then(if (appearance.bottomNav) Modifier else Modifier.navigationBarsPadding()),
            ) {
                UpdateBar(container)
                MiniPlayer(container.player, onOpen = { nav.push(Route.Player) }, onMenu = { miniMenuFor = it }, translucent = glass)
                if (appearance.bottomNav) NavigationBar(containerColor = if (glass) Color.Transparent else NavigationBarDefaults.containerColor) {
                    val items = listOf(
                        Triple(Route.Library, R.drawable.ic_library, R.string.nav_library),
                        Triple(Route.Explore, R.drawable.ic_radio, R.string.nav_explore),
                        Triple(Route.Downloads, R.drawable.ic_download, R.string.nav_downloads),
                        Triple(Route.Settings, R.drawable.ic_tune, R.string.nav_settings),
                    )
                    items.forEach { (route, icon, label) ->
                        NavigationBarItem(
                            selected = nav.topLevel == route,
                            onClick = { nav.switchTo(route) },
                            icon = { Icon(painterResource(icon), null) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        // With glass, content runs under the bottom bar (and is blurred there); lists add the bar
        // height as bottom padding. Without glass, content simply stops above the bar.
        val bottom = padding.calculateBottomPadding()
        Box(if (glass) Modifier.hazeSource(haze) else Modifier.padding(padding)) {
          val queued by container.downloads.queuedIds.collectAsState()
          val cached by container.cachedKeys.collectAsState()
          val playingId = container.player.state.collectAsState().value.trackId
          // The stream cache grows while listening: re-check it when the track changes.
          LaunchedEffect(playingId) { container.refreshCachedKeys() }
          val missing by container.musicStorage.missing.collectAsState()
          LaunchedEffect(missing) { MissingFiles.ids = missing }
          val dislikedIds by remember { container.database.userDataDao().observeDislikedIds() }.collectAsState(initial = emptyList())
          val disliked = remember(dislikedIds) { dislikedIds.toSet() }
          LaunchedEffect(disliked) { Dislikes.ids = disliked }
          val duplicates by container.duplicates.collectAsState()
          LaunchedEffect(duplicates) { HiddenCopies.ids = duplicates.hidden }
          val collections by container.cloud.collections.collectAsState()
          val badges = remember(collections) { CollectionBadges(collections) }
          val marks = remember(queued, cached, missing, disliked, duplicates, badges) {
              TrackMarks(queued, cached, missing, disliked, duplicates.hidden, duplicates.otherCopy, badges)
          }
          val askQuality by QualityPrompt.pending.collectAsState()
          askQuality?.let { QualityDialog(container, it) { QualityPrompt.pending.value = null } }
          // Each back-stack entry keeps its saved state, so going back returns to the same tab,
          // filter and scroll position; entries that leave the stack forget theirs.
          val keys = nav.keys
          val known = remember { HashSet<String>() }
          LaunchedEffect(keys) {
              (known - keys.toSet()).forEach(screens::removeState)
              known.clear(); known.addAll(keys)
          }
          CompositionLocalProvider(LocalBottomBarPadding provides if (glass) bottom else 0.dp, LocalTrackMarks provides marks) {
           screens.SaveableStateProvider(keys.last()) {
            when (val r = nav.current) {
                Route.Library -> LibraryScreen(container, nav, showTopActions = !appearance.bottomNav)
                Route.Explore -> ExploreScreen(container, nav)
                Route.Downloads -> DownloadsScreen(container)
                Route.Settings -> SettingsScreen(
                    container,
                    onOpenFolders = { nav.push(Route.Folders) },
                    onOpenSound = { nav.push(Route.Sound) },
                    onOpenCloud = { nav.push(Route.Cloud) },
                    onOpenStorage = { nav.push(Route.Storage) },
                    onOpenSupport = { nav.push(Route.Support) },
                )
                Route.Cloud -> CloudScreen(container, onBack = { nav.pop() })
                Route.Storage -> StorageScreen(container, onBack = { nav.pop() })
                Route.Support -> SupportScreen(onBack = { nav.pop() })
                Route.Folders -> FoldersScreen(container, setupMode = false, onBack = { nav.pop() })
                Route.Sound -> SoundScreen(container, onBack = { nav.pop() })
                is Route.Album -> AlbumScreen(container, nav, r)
                is Route.Artist -> ArtistScreen(container, nav, r)
                is Route.Playlist -> PlaylistScreen(container, nav, r)
                is Route.CloudPlaylist -> CloudPlaylistScreen(container, nav, r)
                is Route.CatalogAlbum -> CatalogAlbumScreen(container, nav, r)
                Route.Player -> Unit
            }
           }
          }
        }
    }
}

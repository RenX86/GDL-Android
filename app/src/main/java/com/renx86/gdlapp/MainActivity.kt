package com.renx86.gdlapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.renx86.gdlapp.data.CookiePreferences
import com.renx86.gdlapp.data.DownloadPreferences
import com.renx86.gdlapp.data.ThemeMode
import com.renx86.gdlapp.data.ThemePreferences
import com.renx86.gdlapp.data.db.DownloadStatus
import com.renx86.gdlapp.ui.*
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.viewmodel.DownloadViewModel
import com.renx86.gdlapp.viewmodel.TrackViewModel
import com.renx86.gdlapp.viewmodel.UpdateViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

// Type-safe navigation routes
@Serializable object MainTabsRoute
@Serializable data class WebViewLoginRoute(val url: String)
@Serializable object ArchiveManagerRoute
@Serializable data class CreatorFeedRoute(val creatorId: Long)

data class BottomNavItem(
    val label: String,
    val icon: ImageVector
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var themePrefs: ThemePreferences
    @Inject lateinit var downloadPrefs: DownloadPreferences
    @Inject lateinit var cookiePrefs: CookiePreferences

    private val _sharedUrl = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val isDark = when (themePrefs.getThemeMode()) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }

        enableEdgeToEdge(
            statusBarStyle = if (isDark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (isDark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )

        if (savedInstanceState == null) {
            _sharedUrl.value = extractSharedUrl(intent)
        }

        setContent {
            val themeMode by themePrefs.themeModeFlow.collectAsStateWithLifecycle()
            val themeStyle by themePrefs.themeStyleFlow.collectAsStateWithLifecycle()

            GDLAndroidTheme(themeMode = themeMode, themeStyle = themeStyle) {
                MainApp(
                    sharedUrl = _sharedUrl.value,
                    onSharedUrlConsumed = {
                        _sharedUrl.value = ""
                        intent?.removeExtra(Intent.EXTRA_TEXT)
                    },
                    initialIntent = intent,
                    downloadPrefs = downloadPrefs,
                    cookiePrefs = cookiePrefs
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = extractSharedUrl(intent)
        if (url.isNotEmpty()) {
            _sharedUrl.value = url
        }
    }

    private fun extractSharedUrl(intent: Intent?): String {
        return when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: ""
            else -> ""
        }
    }
}

@Composable
fun MainApp(
    sharedUrl: String = "",
    onSharedUrlConsumed: () -> Unit = {},
    initialIntent: Intent? = null,
    downloadPrefs: DownloadPreferences,
    cookiePrefs: CookiePreferences
) {
    val navController = rememberNavController()
    val viewModel: DownloadViewModel = hiltViewModel()
    val updateViewModel: UpdateViewModel = hiltViewModel()
    val trackViewModel: TrackViewModel = hiltViewModel()

    val showUpdateSheet by updateViewModel.showSheet.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Contextual POST_NOTIFICATIONS request via ActivityResultContracts
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { /* Optional: notification updates check permission safely */ }
    )

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Check for intents delivered while the app is active
    DisposableEffect(context) {
        val listener = androidx.core.util.Consumer<Intent> { newIntent ->
            if (newIntent.getBooleanExtra("EXTRA_OPEN_UPDATE", false)) {
                newIntent.removeExtra("EXTRA_OPEN_UPDATE")
                if (updateViewModel.state.value is com.renx86.gdlapp.viewmodel.UpdateState.Idle) {
                    updateViewModel.checkNow()
                } else {
                    updateViewModel.openSheet()
                }
            }
        }
        (context as ComponentActivity).addOnNewIntentListener(listener)
        onDispose {
            context.removeOnNewIntentListener(listener)
        }
    }

    // Handle the initial intent and launch check
    LaunchedEffect(Unit) {
        if (initialIntent?.getBooleanExtra("EXTRA_OPEN_UPDATE", false) == true) {
            initialIntent.removeExtra("EXTRA_OPEN_UPDATE")
            if (updateViewModel.state.value is com.renx86.gdlapp.viewmodel.UpdateState.Idle) {
                updateViewModel.checkNow()
            } else {
                updateViewModel.openSheet()
            }
        } else {
            updateViewModel.checkOnLaunch()
        }
    }

    // Pop any sub-route (WebView / Archive) back to MainTabs when a new shared URL arrives
    LaunchedEffect(sharedUrl) {
        if (sharedUrl.isNotEmpty()) {
            navController.popBackStack(MainTabsRoute, inclusive = false)
        }
    }

    if (showUpdateSheet) {
        UpdateSheet(viewModel = updateViewModel, onDismiss = { updateViewModel.closeSheet() })
    }

    NavHost(
        navController = navController,
        startDestination = MainTabsRoute,
        enterTransition = { slideInHorizontally(tween(250)) { it } },
        exitTransition = { slideOutHorizontally(tween(250)) { -it } },
        popEnterTransition = { slideInHorizontally(tween(250)) { -it } },
        popExitTransition = { slideOutHorizontally(tween(250)) { it } }
    ) {
        composable<MainTabsRoute> {
            MainTabsScreen(
                sharedUrl = sharedUrl,
                onSharedUrlConsumed = onSharedUrlConsumed,
                viewModel = viewModel,
                updateViewModel = updateViewModel,
                trackViewModel = trackViewModel,
                downloadPrefs = downloadPrefs,
                rootNavController = navController
            )
        }

        composable<CreatorFeedRoute> {
            CreatorFeedScreen(
                onNavigateBack = { navController.popBackStack() },
                onLoginToSite = { url ->
                    navController.navigate(WebViewLoginRoute(url))
                }
            )
        }

        composable<ArchiveManagerRoute> {
            ArchiveManagerScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<WebViewLoginRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<WebViewLoginRoute>()
            WebViewLoginScreen(
                initialUrl = route.url,
                cookiePrefs = cookiePrefs,
                onCookiesSaved = {
                    navController.popBackStack()
                },
                onCancel = {
                    navController.popBackStack()
                }
            )
        }
    }
}

@Composable
fun MainTabsScreen(
    sharedUrl: String,
    onSharedUrlConsumed: () -> Unit,
    viewModel: DownloadViewModel,
    updateViewModel: UpdateViewModel,
    trackViewModel: TrackViewModel,
    downloadPrefs: DownloadPreferences,
    rootNavController: NavHostController
) {
    val pagerState = rememberPagerState(pageCount = { 5 })
    val coroutineScope = rememberCoroutineScope()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val totalUnreadPosts by trackViewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val trackedCreators by trackViewModel.trackedCreators.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val trackedCreatorKeys = remember(trackedCreators) {
        trackedCreators.map { "${it.creator.platform.lowercase()}:${it.creator.username.lowercase()}" }.toSet()
    }

    val activeDownloads = remember(downloads) {
        downloads.filter { DownloadStatus.isActiveOrQueued(it.status) }
    }
    val completedCount = remember(downloads) {
        downloads.count { it.status == DownloadStatus.COMPLETED }
    }

    // Jump to Home tab when a URL is shared into the app while browsing another tab
    LaunchedEffect(sharedUrl) {
        if (sharedUrl.isNotEmpty() && pagerState.currentPage != 0) {
            pagerState.scrollToPage(0)
        }
    }

    // Return to Home tab on system back when on a secondary tab
    BackHandler(enabled = pagerState.currentPage != 0) {
        coroutineScope.launch { pagerState.animateScrollToPage(0) }
    }

    val navItems = remember {
        listOf(
            BottomNavItem("Home", Icons.Default.Home),
            BottomNavItem("Track", Icons.Default.People),
            BottomNavItem("History", Icons.Default.History),
            BottomNavItem("Files", Icons.Default.Folder),
            BottomNavItem("Settings", Icons.Default.Settings)
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = NeoBackground,
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NeoBackground)
            ) {
                HorizontalDivider(thickness = 3.dp, color = NeoBorder)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    val tabWidth = maxWidth / navItems.size
                    val indicatorOffset by animateDpAsState(
                        targetValue = tabWidth * pagerState.currentPage,
                        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
                        label = "tabIndicator"
                    )

                    // Sliding Indicator background
                    Box(modifier = Modifier.matchParentSize()) {
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                                .width(tabWidth)
                                .fillMaxHeight()
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .background(NeoYellow)
                                .border(2.dp, NeoBorder)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        navItems.forEachIndexed { index, item ->
                            val isSelected = pagerState.currentPage == index
                            val itemColor = if (isSelected) NeoOnAccent else NeoText
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = isSelected,
                                        role = Role.Tab,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(index)
                                            }
                                        }
                                    )
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Icon(
                                        item.icon,
                                        contentDescription = null,
                                        tint = itemColor,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    if (index == 1 && totalUnreadPosts > 0) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = 8.dp, y = (-4).dp)
                                                .background(NeoPink)
                                                .border(1.5.dp, NeoBorder)
                                                .padding(horizontal = 4.dp, vertical = 1.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (totalUnreadPosts > 99) "99+" else "$totalUnreadPosts",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 8.sp,
                                                lineHeight = 9.sp,
                                                color = NeoOnAccent
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = item.label.uppercase(),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.sp,
                                    color = itemColor
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) { page ->
            when (page) {
                0 -> {
                    HomeScreen(
                        updateViewModel = updateViewModel,
                        downloadPrefs = downloadPrefs,
                        initialUrl = sharedUrl,
                        onSharedUrlConsumed = onSharedUrlConsumed,
                        activeDownloads = activeDownloads,
                        isDownloading = activeDownloads.isNotEmpty(),
                        onDownload = { url -> viewModel.enqueue(url) },
                        onRetry = { viewModel.retry(it) },
                        onRemove = { viewModel.removeItem(it) },
                        onCancel = { viewModel.cancelDownload(it) }
                    )
                }
                1 -> {
                    TrackScreen(
                        viewModel = trackViewModel,
                        onOpenCreator = { creatorId ->
                            rootNavController.navigate(CreatorFeedRoute(creatorId))
                        },
                        onLoginToSite = { url ->
                            rootNavController.navigate(WebViewLoginRoute(url))
                        }
                    )
                }
                2 -> {
                    HistoryScreen(
                        downloads = downloads,
                        onRetry = { viewModel.retry(it) },
                        onRemove = { viewModel.removeItem(it) },
                        onCancel = { viewModel.cancelDownload(it) },
                        onClearAll = { viewModel.clearAllHistory() },
                        trackedCreatorKeys = trackedCreatorKeys,
                        onTrackCreatorUrl = { url ->
                            trackViewModel.trackFromHistoryUrl(url) { _, msg ->
                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
                3 -> FileBrowserScreen(
                    downloadPrefs = downloadPrefs,
                    completedDownloadCount = completedCount
                )
                4 -> SettingsScreen(
                    updateViewModel = updateViewModel,
                    onLoginToSite = { url ->
                        rootNavController.navigate(WebViewLoginRoute(url))
                    },
                    onManageArchive = {
                        rootNavController.navigate(ArchiveManagerRoute)
                    }
                )
            }
        }
    }
}

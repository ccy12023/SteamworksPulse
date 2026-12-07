package com.steampulse.monitor

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.steampulse.monitor.service.SteamMonitorService
import com.steampulse.monitor.service.SteamSyncWorker
import com.steampulse.monitor.ui.MainViewModel
import com.steampulse.monitor.ui.screens.DashboardScreen
import com.steampulse.monitor.ui.screens.HistoryScreen
import com.steampulse.monitor.ui.screens.PortalWebViewScreen
import com.steampulse.monitor.ui.screens.ReviewsScreen
import com.steampulse.monitor.ui.screens.SettingsScreen
import com.steampulse.monitor.ui.theme.SteamPulseTheme
import com.steampulse.monitor.ui.theme.SteamSurfaceDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SteamPulseTheme {
                SteamPulseRoot()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as SteamPulseApp
        val st = app.repository.state.value
        if (st.monitoringEnabled && st.config.effectiveGames().isNotEmpty()) {
            SteamSyncWorker.schedule(this)
            SteamMonitorService.scheduleDailyDigestAlarmFromContext(this)
            if (!SteamMonitorService.isRunning.value) {
                SteamMonitorService.start(this)
            }
        }
    }
}

private enum class NavTab(val label: String, val icon: ImageVector) {
    DASHBOARD("总览", Icons.Default.Dashboard),
    HISTORY("报表", Icons.Default.BarChart),
    COMMUNITY("社区", Icons.Default.Forum),
    PORTAL("后台", Icons.Default.Language),
    SETTINGS("设置", Icons.Default.Settings)
}

@Composable
private fun SteamPulseRoot(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val isServiceRunning by vm.isServiceRunning.collectAsStateWithLifecycle()
    val toast by vm.toastMessage.collectAsStateWithLifecycle()
    val isTestingKey by vm.isTestingKey.collectAsStateWithLifecycle()
    val translatedReviews by vm.translatedReviews.collectAsStateWithLifecycle()
    val translatingIds by vm.translatingReviewIds.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(toast) {
        val msg = toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.consumeToast()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = SteamSurfaceDark) {
                NavTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (NavTab.entries[selectedTabIndex]) {
                NavTab.DASHBOARD -> DashboardScreen(
                    state = state,
                    isServiceRunning = isServiceRunning,
                    onToggleMonitoring = vm::toggleMonitoring,
                    onPollNow = vm::pollNow,
                    onSwitchGame = vm::switchActiveGame,
                    onNavigateToPortal = { selectedTabIndex = NavTab.PORTAL.ordinal },
                    onNavigateToSettings = { selectedTabIndex = NavTab.SETTINGS.ordinal },
                    onSendTestNotification = vm::sendTestNotification,
                    onClearAlerts = vm::clearAlerts
                )

                NavTab.HISTORY -> HistoryScreen(
                    state = state,
                    onSyncFinancialNow = { vm.syncFinancialNow(forceFull = false) },
                    onForceResyncFinancial = { vm.syncFinancialNow(forceFull = true) },
                    onSyncWishlistsNow = vm::syncWishlistsNow,
                    onExportSalesCsv = vm::exportSalesCsv,
                    onExportWishlistCsv = vm::exportWishlistCsv,
                    onShareReportImage = vm::shareReportImage,
                    onNavigateToSettings = { selectedTabIndex = NavTab.SETTINGS.ordinal }
                )

                NavTab.COMMUNITY -> ReviewsScreen(
                    state = state,
                    translatedReviews = translatedReviews,
                    translatingIds = translatingIds,
                    onRefreshReviews = vm::pollReviewsNow,
                    onRefreshDiscussions = vm::pollDiscussionsNow,
                    onTranslateReview = vm::translateReview
                )

                NavTab.PORTAL -> PortalWebViewScreen(
                    appId = state.config.appId,
                    onSyncCookiesAndDom = { cookies, domText ->
                        vm.onWebViewSynced(cookies, domText)
                    }
                )

                NavTab.SETTINGS -> SettingsScreen(
                    state = state,
                    initialApiKey = vm.getStoredFinancialApiKey(),
                    isTestingKey = isTestingKey,
                    onAddOrSaveGame = vm::addGame,
                    onSwitchGame = vm::switchActiveGame,
                    onRemoveGame = vm::removeGame,
                    onFetchGameName = vm::fetchGameNameFromStore,
                    onUpdateCurrencySettings = vm::updateCurrencySettings,
                    onUpdateMilestoneTargets = vm::updateMilestoneTargets,
                    onSendDailyDigestPreview = vm::sendDailyDigestPreview,
                    onSaveApiKey = vm::saveFinancialApiKey,
                    onTestApiKey = vm::testFinancialApiKey,
                    onUpdateConfig = vm::updateConfig,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }
        }
    }
}

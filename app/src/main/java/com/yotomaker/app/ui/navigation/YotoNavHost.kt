package com.yotomaker.app.ui.navigation

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.yotomaker.app.AppContainer
import com.yotomaker.app.ui.clone.CloneScreen
import com.yotomaker.app.ui.clone.CloneViewModel
import com.yotomaker.app.ui.inspector.InspectorScreen
import com.yotomaker.app.ui.inspector.InspectorViewModel
import com.yotomaker.app.ui.settings.SettingsSheet
import com.yotomaker.app.ui.vault.VaultScreen
import com.yotomaker.app.ui.vault.VaultViewModel

enum class MainTab(
    val route: String,
    val label: String,
) {
    CLONE("clone", "Копирай"),
    VAULT("vault", "Библиотека"),
    CREATE("create", "Създай"),
    INSPECTOR("inspector", "Инспектор"),
}

private fun MainTab.icon(): ImageVector = when (this) {
    MainTab.CLONE -> Icons.Filled.ContentCopy
    MainTab.VAULT -> Icons.Filled.LibraryMusic
    MainTab.CREATE -> Icons.Filled.AddCircle
    MainTab.INSPECTOR -> Icons.Filled.Memory
}

/**
 * Material 3 bottom-navigation shell hosting the four main Yoto Maker sections,
 * shared NFC availability banner, and single-active-tab NFC dispatch gating.
 */
@Composable
fun YotoNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    val cloneViewModel: CloneViewModel = viewModel(factory = CloneViewModel.factory(container))
    val vaultViewModel: VaultViewModel = viewModel(factory = VaultViewModel.factory(container))
    val inspectorViewModel: InspectorViewModel = viewModel(factory = InspectorViewModel.factory(container))

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    LaunchedEffect(currentRoute) {
        cloneViewModel.setActive(currentRoute == MainTab.CLONE.route)
        vaultViewModel.setActive(currentRoute == MainTab.VAULT.route)
        inspectorViewModel.setActive(currentRoute == MainTab.INSPECTOR.route)
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val nfcAvailable = container.nfcReaderController.nfcAvailable
    var nfcEnabled by remember { mutableStateOf(container.nfcReaderController.nfcEnabled) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, container) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nfcEnabled = container.nfcReaderController.nfcEnabled
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        modifier = modifier,
        bottomBar = {
            YotoBottomNavigationBar(navController = navController)
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            if (!nfcAvailable) {
                NfcStatusBanner(
                    message = "Устройството няма NFC хардуер.",
                    showSettingsButton = false,
                    onOpenSettings = {},
                )
            } else if (!nfcEnabled) {
                NfcStatusBanner(
                    message = "NFC е изключен. Включете го, за да четете и записвате Yoto карти.",
                    showSettingsButton = true,
                    onOpenSettings = {
                        val intent = Intent(Settings.ACTION_NFC_SETTINGS).apply {
                            if (context !is Activity) {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        }
                        runCatching { context.startActivity(intent) }
                    },
                )
            }

            NavHost(
                navController = navController,
                startDestination = MainTab.CLONE.route,
                modifier = Modifier.weight(1f),
            ) {
                composable(MainTab.CLONE.route) {
                    CloneScreen(viewModel = cloneViewModel)
                }
                composable(MainTab.VAULT.route) {
                    VaultScreen(viewModel = vaultViewModel)
                }
                composable(MainTab.CREATE.route) {
                    CreatePhase2Placeholder()
                }
                composable(MainTab.INSPECTOR.route) {
                    InspectorScreen(
                        viewModel = inspectorViewModel,
                        onOpenSettings = { showSettingsSheet = true },
                    )
                }
            }
        }
    }

    if (showSettingsSheet) {
        SettingsSheet(
            settingsStore = container.appSettingsStore,
            authManager = container.yotoAuthManager,
            onDismiss = { showSettingsSheet = false },
        )
    }
}

@Composable
private fun NfcStatusBanner(
    message: String,
    showSettingsButton: Boolean,
    onOpenSettings: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            if (showSettingsButton) {
                TextButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Настройки",
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun YotoBottomNavigationBar(navController: NavHostController) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    NavigationBar {
        MainTab.entries.forEach { tab ->
            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(tab.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = {
                    Icon(
                        imageVector = tab.icon(),
                        contentDescription = null,
                    )
                },
                label = {
                    Text(
                        text = tab.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun CreatePhase2Placeholder() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = MainTab.CREATE.icon(),
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = MainTab.CREATE.label,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Създаване и качване на Yoto плейлисти — идва във Фаза 2",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

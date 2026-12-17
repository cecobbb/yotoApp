package com.yotomaker.app.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.yotomaker.app.AppContainer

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
 * Material 3 bottom-navigation shell hosting the four main Yoto Maker sections.
 */
@Composable
fun YotoNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    cloneContent: @Composable () -> Unit = {
        DefaultTabPlaceholder(
            tab = MainTab.CLONE,
            description = if (container.nfcReaderController.nfcAvailable) {
                "Допрете Yoto карта, за да я прочетете и копирате."
            } else {
                "NFC не е наличен на това устройство."
            },
        )
    },
    vaultContent: @Composable () -> Unit = {
        DefaultTabPlaceholder(
            tab = MainTab.VAULT,
            description = "Запазени Yoto карти в локалната библиотека.",
        )
    },
    inspectorContent: @Composable () -> Unit = {
        DefaultTabPlaceholder(
            tab = MainTab.INSPECTOR,
            description = "Диагностика на NFC чипа (MF0UL11 / 48B).",
        )
    },
) {
    Scaffold(
        modifier = modifier,
        bottomBar = {
            YotoBottomNavigationBar(navController = navController)
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = MainTab.CLONE.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(MainTab.CLONE.route) {
                cloneContent()
            }
            composable(MainTab.VAULT.route) {
                vaultContent()
            }
            composable(MainTab.CREATE.route) {
                CreatePhase2Placeholder()
            }
            composable(MainTab.INSPECTOR.route) {
                inspectorContent()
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
                        contentDescription = tab.label,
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
    DefaultTabPlaceholder(
        tab = MainTab.CREATE,
        description = "Създаване и качване на Yoto плейлисти — идва във Фаза 2",
    )
}

@Composable
private fun DefaultTabPlaceholder(
    tab: MainTab,
    description: String,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = tab.icon(),
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = tab.label,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

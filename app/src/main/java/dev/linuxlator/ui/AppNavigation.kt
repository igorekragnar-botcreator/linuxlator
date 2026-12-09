package dev.linuxlator.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.linuxlator.AppGraph
import dev.linuxlator.ui.screens.CatalogScreen
import dev.linuxlator.ui.screens.ContainerSettingsScreen
import dev.linuxlator.ui.screens.ContainersScreen
import dev.linuxlator.ui.screens.ImageDetailsScreen
import dev.linuxlator.ui.screens.LinuxScreen
import dev.linuxlator.ui.screens.OnboardingScreen
import dev.linuxlator.ui.screens.SettingsScreen
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Surface
import dev.linuxlator.ui.theme.TextSecondary
import kotlinx.coroutines.launch

object Routes {
    const val ONBOARDING = "onboarding"
    const val CATALOG = "catalog"
    const val CONTAINERS = "containers"
    const val SETTINGS = "settings"
    const val IMAGE = "image/{imageId}"
    const val CONTAINER_SETTINGS = "container/{containerId}/settings"
    const val LINUX = "linux/{containerId}"

    fun image(id: String) = "image/$id"
    fun containerSettings(id: String) = "container/$id/settings"
    fun linux(id: String) = "linux/$id"
}

@Composable
fun AppNavigation(graph: AppGraph, pending: MutableState<String?>) {
    val onboarding by graph.settings.onboardingDone.collectAsState(initial = null)
    if (onboarding == null) {
        LoadingScreen()
        return
    }

    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val start = if (onboarding == true) Routes.CATALOG else Routes.ONBOARDING

    NavHost(navController = nav, startDestination = start) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onDone = {
                    scope.launch {
                        graph.settings.setOnboardingDone(true)
                        nav.navigate(Routes.CATALOG) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
            )
        }

        composable(Routes.CATALOG) {
            MainShell(nav, Routes.CATALOG) { padding ->
                CatalogScreen(nav, graph, Modifier.padding(padding))
            }
        }

        composable(Routes.CONTAINERS) {
            MainShell(nav, Routes.CONTAINERS) { padding ->
                ContainersScreen(nav, graph, Modifier.padding(padding))
            }
        }

        composable(Routes.SETTINGS) {
            MainShell(nav, Routes.SETTINGS) { padding ->
                SettingsScreen(graph, Modifier.padding(padding))
            }
        }

        composable(
            Routes.IMAGE,
            arguments = listOf(navArgument("imageId") { type = NavType.StringType })
        ) { entry ->
            val id = entry.arguments?.getString("imageId").orEmpty()
            ImageDetailsScreen(nav, graph, id)
        }

        composable(
            Routes.CONTAINER_SETTINGS,
            arguments = listOf(navArgument("containerId") { type = NavType.StringType })
        ) { entry ->
            val id = entry.arguments?.getString("containerId").orEmpty()
            ContainerSettingsScreen(nav, graph, id)
        }

        composable(
            Routes.LINUX,
            arguments = listOf(navArgument("containerId") { type = NavType.StringType })
        ) { entry ->
            val id = entry.arguments?.getString("containerId").orEmpty()
            LinuxScreen(nav, graph, id)
        }
    }

    LaunchedEffect(pending.value) {
        val id = pending.value
        if (id != null) {
            pending.value = null
            nav.navigate(Routes.linux(id)) { launchSingleTop = true }
        }
    }
}

@Composable
private fun MainShell(
    nav: NavController,
    selected: String,
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        containerColor = Background,
        bottomBar = {
            NavigationBar(containerColor = Surface) {
                NavigationBarItem(
                    selected = selected == Routes.CATALOG,
                    onClick = { nav.switchTab(Routes.CATALOG) },
                    icon = { Text("🐧") },
                    label = { Text("Каталог") }
                )
                NavigationBarItem(
                    selected = selected == Routes.CONTAINERS,
                    onClick = { nav.switchTab(Routes.CONTAINERS) },
                    icon = { Text("📦") },
                    label = { Text("Контейнеры") }
                )
                NavigationBarItem(
                    selected = selected == Routes.SETTINGS,
                    onClick = { nav.switchTab(Routes.SETTINGS) },
                    icon = { Text("⚙") },
                    label = { Text("Настройки") }
                )
            }
        }
    ) { padding ->
        content(padding)
    }
}

private fun NavController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.CATALOG) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun LoadingScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🐧", style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.SansSerif)
            Text(
                "Linuxlator",
                style = MaterialTheme.typography.titleLarge,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(16.dp))
            CircularProgressIndicator()
        }
    }
}

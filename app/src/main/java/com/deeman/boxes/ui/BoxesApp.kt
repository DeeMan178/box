package com.deeman.boxes.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.ui.screens.BoxDetailScreen
import com.deeman.boxes.ui.screens.BoxEditScreen
import com.deeman.boxes.ui.screens.BoxListScreen
import com.deeman.boxes.ui.screens.ConflictsScreen
import com.deeman.boxes.ui.screens.ImportScreen
import com.deeman.boxes.ui.screens.ItemEditScreen
import com.deeman.boxes.ui.screens.SearchScreen
import com.deeman.boxes.ui.screens.SettingsScreen

object Routes {
    const val BOXES = "boxes"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val IMPORT = "import"
    const val CONFLICTS = "conflicts"

    const val BOX_NEW = "boxnew"
    const val BOX_DETAIL = "boxdetail/{boxId}"
    const val BOX_EDIT = "boxedit/{boxId}"
    const val ITEM_EDIT = "itemedit/{itemId}"
    const val ITEM_NEW = "itemnew/{boxId}"

    fun boxDetail(boxId: String) = "boxdetail/$boxId"
    fun boxEdit(boxId: String) = "boxedit/$boxId"
    fun itemEdit(itemId: String) = "itemedit/$itemId"
    fun itemNew(boxId: String) = "itemnew/$boxId"
}

@Composable
fun BoxesApp(container: AppContainer) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.BOXES) {
        composable(Routes.BOXES) {
            BoxListScreen(
                container = container,
                onOpenBox = { boxId -> navController.navigate(Routes.boxDetail(boxId)) },
                onSearch = { navController.navigate(Routes.SEARCH) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenConflicts = { navController.navigate(Routes.CONFLICTS) },
                onCreateBox = { navController.navigate(Routes.BOX_NEW) },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onOpenItem = { itemId -> navController.navigate(Routes.itemEdit(itemId)) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onOpenImport = { navController.navigate(Routes.IMPORT) },
                onOpenConflicts = { navController.navigate(Routes.CONFLICTS) },
            )
        }
        composable(Routes.IMPORT) {
            ImportScreen(container = container, onBack = { navController.popBackStack() })
        }
        composable(Routes.CONFLICTS) {
            ConflictsScreen(container = container, onBack = { navController.popBackStack() })
        }
        composable(Routes.BOX_NEW) {
            BoxEditScreen(container = container, boxId = null, onBack = { navController.popBackStack() })
        }
        composable(
            route = Routes.BOX_DETAIL,
            arguments = listOf(navArgument("boxId") { type = NavType.StringType }),
        ) { entry ->
            val boxId = entry.arguments?.getString("boxId").orEmpty()
            BoxDetailScreen(
                container = container,
                boxId = boxId,
                onBack = { navController.popBackStack() },
                onEditBox = { navController.navigate(Routes.boxEdit(boxId)) },
                onAddItem = { navController.navigate(Routes.itemNew(boxId)) },
                onOpenItem = { itemId -> navController.navigate(Routes.itemEdit(itemId)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenConflicts = { navController.navigate(Routes.CONFLICTS) },
            )
        }
        composable(
            route = Routes.BOX_EDIT,
            arguments = listOf(navArgument("boxId") { type = NavType.StringType }),
        ) { entry ->
            BoxEditScreen(
                container = container,
                boxId = entry.arguments?.getString("boxId"),
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.ITEM_EDIT,
            arguments = listOf(navArgument("itemId") { type = NavType.StringType }),
        ) { entry ->
            ItemEditScreen(
                container = container,
                itemId = entry.arguments?.getString("itemId"),
                preselectedBoxId = null,
                onBack = { navController.popBackStack() },
                onOpenBox = { boxId -> navController.navigate(Routes.boxDetail(boxId)) },
            )
        }
        composable(
            route = Routes.ITEM_NEW,
            arguments = listOf(navArgument("boxId") { type = NavType.StringType }),
        ) { entry ->
            ItemEditScreen(
                container = container,
                itemId = null,
                preselectedBoxId = entry.arguments?.getString("boxId"),
                onBack = { navController.popBackStack() },
                onOpenBox = { boxId -> navController.navigate(Routes.boxDetail(boxId)) },
            )
        }
    }
}

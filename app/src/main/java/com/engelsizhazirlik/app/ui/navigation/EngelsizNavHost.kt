package com.engelsizhazirlik.app.ui.navigation

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.ui.screens.library.BookDetailRoute
import com.engelsizhazirlik.app.ui.screens.library.LibraryRoute
import com.engelsizhazirlik.app.ui.screens.library.LibraryViewModel
import com.engelsizhazirlik.app.ui.screens.onboarding.OnboardingRoute
import com.engelsizhazirlik.app.ui.screens.quiz.QuizRoute
import com.engelsizhazirlik.app.ui.screens.result.ResultRoute
import com.engelsizhazirlik.app.ui.screens.result.WrongReviewRoute
import com.engelsizhazirlik.app.ui.screens.settings.SettingsRoute
import com.engelsizhazirlik.app.ui.screens.stats.StatsRoute
import com.engelsizhazirlik.app.ui.screens.study.StudyReaderRoute

object Routes {
    const val ONBOARDING = "onboarding"
    const val LIBRARY = "library"
    const val STATS = "stats"
    const val SETTINGS = "settings"
    const val BOOK_DETAIL = "book/{bookId}"
    const val STUDY_READER = "study/{sectionId}"
    const val QUIZ = "quiz/{attemptId}"
    const val RESULT = "result/{attemptId}"
    const val WRONG_REVIEW = "wrong_review/{attemptId}"

    fun bookDetail(bookId: String) = "book/$bookId"
    fun studyReader(sectionId: String) = "study/$sectionId"
    fun quiz(attemptId: String) = "quiz/$attemptId"
    fun result(attemptId: String) = "result/$attemptId"
    fun wrongReview(attemptId: String) = "wrong_review/$attemptId"
}

@Composable
fun EngelsizNavHost(
    onboardingCompleted: Boolean,
    incomingImportUri: Uri?,
    onIncomingUriConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val libraryViewModel: LibraryViewModel = hiltViewModel()

    LaunchedEffect(incomingImportUri) {
        if (incomingImportUri != null) {
            libraryViewModel.importDocumentUri(incomingImportUri)
            onIncomingUriConsumed()
            navController.navigate(Routes.LIBRARY) {
                launchSingleTop = true
            }
        }
    }

    val startDest = if (onboardingCompleted) Routes.LIBRARY else Routes.ONBOARDING

    val renderBottomBar: @Composable (String) -> Unit = { activeRoute ->
        val libLabel = stringResource(R.string.nav_library)
        val libClick = stringResource(R.string.nav_library_click)
        val statsLabel = stringResource(R.string.nav_stats)
        val statsClick = stringResource(R.string.nav_stats_click)
        val settingsLabel = stringResource(R.string.nav_settings)
        val settingsClick = stringResource(R.string.nav_settings_click)

        NavigationBar {
            NavigationBarItem(
                selected = activeRoute == Routes.LIBRARY,
                onClick = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.LIBRARY) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                label = { Text(libLabel) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics {
                        onClick(label = libClick) {
                            navController.navigate(Routes.LIBRARY) {
                                popUpTo(Routes.LIBRARY) { inclusive = true }
                                launchSingleTop = true
                            }
                            true
                        }
                    }
            )
            NavigationBarItem(
                selected = activeRoute == Routes.STATS,
                onClick = {
                    navController.navigate(Routes.STATS) {
                        launchSingleTop = true
                    }
                },
                icon = { Icon(Icons.Filled.BarChart, contentDescription = null) },
                label = { Text(statsLabel) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics {
                        onClick(label = statsClick) {
                            navController.navigate(Routes.STATS) {
                                launchSingleTop = true
                            }
                            true
                        }
                    }
            )
            NavigationBarItem(
                selected = activeRoute == Routes.SETTINGS,
                onClick = {
                    navController.navigate(Routes.SETTINGS) {
                        launchSingleTop = true
                    }
                },
                icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                label = { Text(settingsLabel) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics {
                        onClick(label = settingsClick) {
                            navController.navigate(Routes.SETTINGS) {
                                launchSingleTop = true
                            }
                            true
                        }
                    }
            )
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDest
    ) {
        composable(Routes.ONBOARDING) {
            OnboardingRoute(
                onFinished = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(Routes.LIBRARY) {
            LibraryRoute(
                onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                onStartAttempt = { attId -> navController.navigate(Routes.quiz(attId)) },
                bottomBar = { renderBottomBar(Routes.LIBRARY) },
                viewModel = libraryViewModel
            )
        }

        composable(
            route = Routes.BOOK_DETAIL,
            arguments = listOf(navArgument("bookId") { type = NavType.StringType })
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            BookDetailRoute(
                bookId = bookId,
                onNavigateBack = { navController.popBackStack() },
                onOpenStudyNote = { secId -> navController.navigate(Routes.studyReader(secId)) },
                onStartAttempt = { attId -> navController.navigate(Routes.quiz(attId)) },
                viewModel = libraryViewModel
            )
        }

        composable(
            route = Routes.STUDY_READER,
            arguments = listOf(navArgument("sectionId") { type = NavType.StringType })
        ) { entry ->
            val secId = entry.arguments?.getString("sectionId").orEmpty()
            StudyReaderRoute(
                sectionId = secId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.QUIZ,
            arguments = listOf(navArgument("attemptId") { type = NavType.StringType })
        ) { entry ->
            val attId = entry.arguments?.getString("attemptId").orEmpty()
            QuizRoute(
                attemptId = attId,
                onExitToLibrary = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.LIBRARY) { inclusive = false }
                        launchSingleTop = true
                    }
                },
                onOpenResult = { finishedId ->
                    navController.navigate(Routes.result(finishedId)) {
                        popUpTo(Routes.QUIZ) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = Routes.RESULT,
            arguments = listOf(navArgument("attemptId") { type = NavType.StringType })
        ) { entry ->
            val attId = entry.arguments?.getString("attemptId").orEmpty()
            ResultRoute(
                attemptId = attId,
                onOpenWrongReview = { id -> navController.navigate(Routes.wrongReview(id)) },
                onRetryAttempt = { newId ->
                    navController.navigate(Routes.quiz(newId)) {
                        popUpTo(Routes.RESULT) { inclusive = true }
                    }
                },
                onBackToLibrary = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.LIBRARY) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(
            route = Routes.WRONG_REVIEW,
            arguments = listOf(navArgument("attemptId") { type = NavType.StringType })
        ) { entry ->
            val attId = entry.arguments?.getString("attemptId").orEmpty()
            WrongReviewRoute(
                attemptId = attId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.STATS) {
            StatsRoute(
                onStartAttempt = { attId -> navController.navigate(Routes.quiz(attId)) },
                bottomBar = { renderBottomBar(Routes.STATS) }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsRoute(
                onOpenOnboarding = { navController.navigate(Routes.ONBOARDING) },
                bottomBar = { renderBottomBar(Routes.SETTINGS) }
            )
        }
    }
}

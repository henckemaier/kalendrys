package com.kalendrys.app.ui.workout

import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument

/**
 * Rotas do treino (v1.12.0, ADR-0004 4.4). A aba tem rota própria (registrada como aba no
 * `KalendrysNavHost`); por cima dela, o treino (por rotina), o modo treino (por sessão) e os exercícios
 * salvos, sem a barra de abas. Voltar de qualquer uma cai na aba Treino, nunca fora do app.
 */
const val WORKOUT_TAB_ROUTE = "workout"

const val WORKOUT_ROUTINE_ID_ARG = "routineId"
const val WORKOUT_ROUTINE_ROUTE = "workout/routine/{$WORKOUT_ROUTINE_ID_ARG}"

fun workoutRoutineRoute(routineId: Long): String = "workout/routine/$routineId"

const val WORKOUT_SESSION_ID_ARG = "sessionId"
const val WORKOUT_SESSION_ROUTE = "workout/session/{$WORKOUT_SESSION_ID_ARG}"

/** O modo treino da sessão [sessionId]; é também o destino do link da notificação do descanso (W4). */
fun workoutSessionRoute(sessionId: Long): String = "workout/session/$sessionId"

const val WORKOUT_SAVED_ROUTE = "workout/saved"

/**
 * Os destinos por cima da aba Treino. [onOpenRoutineEditor] abre o editor da rotina (montar os
 * exercícios).
 */
fun NavGraphBuilder.workoutDestinations(
    navController: NavHostController,
    onOpenRoutineEditor: (Long) -> Unit,
) {
    composable(
        route = WORKOUT_ROUTINE_ROUTE,
        arguments = listOf(navArgument(WORKOUT_ROUTINE_ID_ARG) { type = NavType.LongType }),
        enterTransition = { slideIntoContainer(SlideDirection.Start) },
        popExitTransition = { slideOutOfContainer(SlideDirection.End) },
    ) {
        WorkoutRoutineScreen(
            onBack = { navController.popIfCurrent(WORKOUT_ROUTINE_ROUTE) },
            onOpenSession = { sessionId ->
                // O treino sai da pilha: voltar do modo treino cai na aba (4.4).
                navController.navigate(workoutSessionRoute(sessionId)) {
                    popUpTo(WORKOUT_ROUTINE_ROUTE) { inclusive = true }
                }
            },
            onEditRoutine = onOpenRoutineEditor,
        )
    }
    composable(
        route = WORKOUT_SESSION_ROUTE,
        arguments = listOf(navArgument(WORKOUT_SESSION_ID_ARG) { type = NavType.LongType }),
        enterTransition = { slideIntoContainer(SlideDirection.Start) },
        popExitTransition = { slideOutOfContainer(SlideDirection.End) },
    ) {
        WorkoutSessionScreen(onBack = { navController.popIfCurrent(WORKOUT_SESSION_ROUTE) })
    }
    composable(
        route = WORKOUT_SAVED_ROUTE,
        enterTransition = { slideIntoContainer(SlideDirection.Start) },
        popExitTransition = { slideOutOfContainer(SlideDirection.End) },
    ) {
        SavedExercisesScreen(onBack = { navController.popIfCurrent(WORKOUT_SAVED_ROUTE) })
    }
}

/** Evita desempilhar duas vezes com toques repetidos em "voltar" durante a animação. */
private fun NavHostController.popIfCurrent(route: String) {
    if (currentDestination?.route == route) popBackStack()
}

package com.example.util.simpletimetracker.navigation.params.screen

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Simple add/edit dialog for a daily goal: a description and an optional daily target in minutes.
 * [typeId] == 0 means a new goal.
 */
@Parcelize
data class QuickGoalDialogParams(
    val typeId: Long = 0,
) : ScreenParams, Parcelable {

    companion object {
        /** Boolean intent extra for MainActivity: open the quick add goal dialog on launch. */
        const val EXTRA_OPEN_QUICK_GOAL = "com.example.util.simpletimetracker.extra.OPEN_QUICK_GOAL"
    }
}

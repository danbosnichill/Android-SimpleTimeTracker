package com.example.util.simpletimetracker.feature_widget.goals

import com.example.util.simpletimetracker.core.interactor.FilterGoalsByDayOfWeekInteractor
import com.example.util.simpletimetracker.core.interactor.GetCurrentRecordsDurationInteractor
import com.example.util.simpletimetracker.domain.color.model.AppColor
import com.example.util.simpletimetracker.domain.prefs.interactor.PrefsInteractor
import com.example.util.simpletimetracker.domain.record.interactor.RunningRecordInteractor
import com.example.util.simpletimetracker.domain.recordType.interactor.RecordTypeGoalInteractor
import com.example.util.simpletimetracker.domain.recordType.interactor.RecordTypeInteractor
import com.example.util.simpletimetracker.domain.recordType.model.RecordType
import com.example.util.simpletimetracker.domain.recordType.model.RecordTypeGoal
import javax.inject.Inject

/**
 * Loads today's state of every goal (= activity) for the daily goals widget.
 */
class WidgetGoalsDataInteractor @Inject constructor(
    private val recordTypeInteractor: RecordTypeInteractor,
    private val runningRecordInteractor: RunningRecordInteractor,
    private val recordTypeGoalInteractor: RecordTypeGoalInteractor,
    private val filterGoalsByDayOfWeekInteractor: FilterGoalsByDayOfWeekInteractor,
    private val getCurrentRecordsDurationInteractor: GetCurrentRecordsDurationInteractor,
    private val prefsInteractor: PrefsInteractor,
) {

    suspend fun load(): Data {
        val runningRecords = runningRecordInteractor.getAll()
        val runningIds = runningRecords.map { it.id }.toSet()
        // A goal explicitly set to 0 minutes means "no goal today": hidden from the widget,
        // unless it's running, so it can still be stopped from here.
        val noGoalToday = prefsInteractor.getNoGoalTodayTypes()
        val types = recordTypeInteractor.getAll()
            .filter { !it.hidden }
            .filter { it.id !in noGoalToday || it.id in runningIds }
        if (types.isEmpty()) return Data(items = emptyList(), isDarkTheme = prefsInteractor.getDarkMode())

        val dailyTargets = filterGoalsByDayOfWeekInteractor
            .execute(recordTypeGoalInteractor.getAllTypeGoals())
            .filter {
                it.range is RecordTypeGoal.Range.Daily &&
                    it.type is RecordTypeGoal.Type.Duration &&
                    it.subtype is RecordTypeGoal.Subtype.Goal
            }
            .groupBy { it.idData.value }
            .mapValues { (_, goals) -> goals.maxOf { it.type.value } * 1000L }
        val todayDurations = getCurrentRecordsDurationInteractor.getAllDailyCurrents(
            typeIds = types.map(RecordType::id).toSet(),
            runningRecords = runningRecords,
        )

        val items = types.map { type ->
            Item(
                id = type.id,
                name = type.name,
                icon = type.icon,
                color = type.color,
                todayMs = todayDurations[type.id]?.duration ?: 0L,
                targetMs = dailyTargets[type.id],
                isRunning = type.id in runningIds,
            )
        }

        return Data(items = items, isDarkTheme = prefsInteractor.getDarkMode())
    }

    data class Data(
        val items: List<Item>,
        val isDarkTheme: Boolean,
    )

    data class Item(
        val id: Long,
        val name: String,
        val icon: String,
        val color: AppColor,
        val todayMs: Long,
        /** Daily target in ms, null if the goal has no target. */
        val targetMs: Long?,
        val isRunning: Boolean,
    ) {
        val isReached: Boolean get() = targetMs != null && todayMs >= targetMs
    }
}

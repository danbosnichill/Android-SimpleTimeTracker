package com.example.util.simpletimetracker.feature_widget.goals

import com.example.util.simpletimetracker.domain.notifications.interactor.UpdateExternalViewsInteractor
import com.example.util.simpletimetracker.domain.record.interactor.AddRunningRecordMediator
import com.example.util.simpletimetracker.domain.record.interactor.RunningRecordInteractor
import com.example.util.simpletimetracker.domain.record.model.RecordBase
import com.example.util.simpletimetracker.domain.recordType.interactor.RecordTypeInteractor
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Starts a goal's timer some minutes in the past, for when the timer was started late.
 * If the goal is already running, moves its start time instead.
 */
class WidgetStartEarlierInteractor @Inject constructor(
    private val recordTypeInteractor: RecordTypeInteractor,
    private val runningRecordInteractor: RunningRecordInteractor,
    private val addRunningRecordMediator: AddRunningRecordMediator,
    private val externalViewsInteractor: UpdateExternalViewsInteractor,
) {

    data class Info(
        val name: String,
        val runningSinceMs: Long?,
    )

    suspend fun getInfo(typeId: Long): Info? {
        val type = recordTypeInteractor.get(typeId) ?: return null
        return Info(
            name = type.name,
            runningSinceMs = runningRecordInteractor.get(typeId)?.timeStarted,
        )
    }

    /**
     * Returns false if the goal no longer exists.
     */
    suspend fun startEarlier(typeId: Long, minutesAgo: Int): Boolean {
        recordTypeInteractor.get(typeId) ?: return false
        val minutes = minutesAgo.coerceIn(MIN_MINUTES, MAX_MINUTES)
        val timeStarted = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(minutes.toLong())

        val running = runningRecordInteractor.get(typeId)
        if (running != null) {
            // Same as editing the running record's start time in the app.
            runningRecordInteractor.add(running.copy(timeStarted = timeStarted))
            externalViewsInteractor.onRunningRecordAdd(
                typeId = typeId,
                tagIds = running.tags.map(RecordBase.Tag::tagId),
                updateNotificationSwitch = true,
                lifecycleEvent = null,
            )
        } else {
            // Skips tag selection, tags from rules are still applied.
            addRunningRecordMediator.startTimer(
                typeId = typeId,
                tags = emptyList(),
                comment = "",
                timeStarted = AddRunningRecordMediator.StartTime.Timestamp(timeStarted),
            )
        }
        return true
    }

    companion object {
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 24 * 60
    }
}

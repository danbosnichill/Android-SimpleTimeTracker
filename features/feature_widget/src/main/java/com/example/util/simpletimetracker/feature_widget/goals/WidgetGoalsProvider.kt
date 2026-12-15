package com.example.util.simpletimetracker.feature_widget.goals

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.example.util.simpletimetracker.core.extension.allowDiskRead
import com.example.util.simpletimetracker.core.utils.PendingIntents
import com.example.util.simpletimetracker.feature_widget.R
import com.example.util.simpletimetracker.feature_widget.common.WidgetTypeClickManager
import com.example.util.simpletimetracker.navigation.params.screen.QuickGoalDialogParams
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * "Daily goals" home screen widget: every goal with today's time and target.
 * Tapping a goal toggles its stopwatch.
 */
@AndroidEntryPoint
class WidgetGoalsProvider : AppWidgetProvider() {

    @Inject
    lateinit var widgetTypeClickManager: WidgetTypeClickManager

    @Inject
    lateinit var dataInteractor: WidgetGoalsDataInteractor

    @Inject
    lateinit var renderer: WidgetGoalsViewsRenderer

    override fun onReceive(context: Context?, intent: Intent?) {
        super.onReceive(context, intent)
        if (context == null || intent == null) return
        when (intent.action) {
            ITEM_CLICK_ACTION -> allowDiskRead { MainScope() }.launch {
                onItemClick(context, intent)
            }
            REFRESH_ACTION -> updateAll(context)
        }
    }

    override fun onUpdate(
        context: Context?,
        appWidgetManager: AppWidgetManager?,
        appWidgetIds: IntArray?,
    ) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) return
        update(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context?,
        appWidgetManager: AppWidgetManager?,
        appWidgetId: Int,
        newOptions: Bundle?,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        if (context == null || appWidgetManager == null) return
        update(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onDisabled(context: Context?) {
        super.onDisabled(context)
        context?.let { scheduleRefresh(it, delayMs = null) }
    }

    private fun update(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        allowDiskRead { MainScope() }.launch {
            val data = runCatching { dataInteractor.load() }
                .onFailure { Timber.e(it) }
                .getOrNull()

            appWidgetIds.forEach { widgetId ->
                val views = getHeaderViews(context, widgetId, data)
                runCatching { appWidgetManager.updateAppWidget(widgetId, views) }
            }
            // Reloads the rows through WidgetGoalsService.
            runCatching { appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.lvWidgetGoals) }

            // Times, progress bars and "goal reached" don't tick by themselves,
            // refresh when a running goal reaches its next whole minute.
            scheduleRefresh(context, delayMs = getNextMinuteDelay(data))
        }
    }

    @Suppress("DEPRECATION") // setRemoteAdapter(Int, Intent) is still the way to support API 24+.
    private fun getHeaderViews(
        context: Context,
        widgetId: Int,
        data: WidgetGoalsDataInteractor.Data?,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_goals_layout)

        // List of goals.
        val serviceIntent = Intent(context, WidgetGoalsService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            // Makes the intent unique per widget, otherwise the system reuses the factory.
            setData(Uri.parse(toUri(Intent.URI_INTENT_SCHEME)))
        }
        views.setRemoteAdapter(R.id.lvWidgetGoals, serviceIntent)
        views.setEmptyView(R.id.lvWidgetGoals, R.id.tvWidgetGoalsEmpty)

        // Row clicks: template filled in by each row with its goal id. Must be mutable.
        val clickIntent = Intent(context, WidgetGoalsProvider::class.java).apply {
            action = ITEM_CLICK_ACTION
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        val clickPendingIntent = PendingIntent.getBroadcast(
            context,
            widgetId,
            clickIntent,
            PendingIntents.getFlags(),
        )
        views.setPendingIntentTemplate(R.id.lvWidgetGoals, clickPendingIntent)

        // "+" opens the app with the quick add goal dialog, the header opens the app.
        getAppPendingIntent(context, requestCode = REQUEST_ADD, openQuickGoal = true)
            ?.let { views.setOnClickPendingIntent(R.id.btnWidgetGoalsAdd, it) }
        getAppPendingIntent(context, requestCode = REQUEST_OPEN, openQuickGoal = false)
            ?.let { views.setOnClickPendingIntent(R.id.containerWidgetGoalsHeader, it) }

        return views
    }

    private suspend fun onItemClick(context: Context, intent: Intent) {
        val typeId = intent.getLongExtra(TYPE_ID_EXTRA, 0L)
        if (typeId == 0L) return
        if (intent.getBooleanExtra(START_EARLIER_EXTRA, false)) {
            runCatching { context.startActivity(WidgetStartEarlierActivity.getStartIntent(context, typeId)) }
                .onFailure { Timber.e(it) }
            return
        }
        widgetTypeClickManager.onClick(
            context = context,
            recordTypeId = typeId,
            onWidgetUpdate = { updateAll(context) },
        )
        // Starting/stopping refreshes this widget through WidgetManager (together with the grid widget).
    }

    private fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, WidgetGoalsProvider::class.java))
        if (ids.isEmpty()) return
        update(context, manager, ids)
    }

    private fun getAppPendingIntent(
        context: Context,
        requestCode: Int,
        openQuickGoal: Boolean,
    ): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        // CLEAR_TOP + SINGLE_TOP delivers the extra to an already running MainActivity (onNewIntent).
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        if (openQuickGoal) intent.putExtra(QuickGoalDialogParams.EXTRA_OPEN_QUICK_GOAL, true)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun getNextMinuteDelay(data: WidgetGoalsDataInteractor.Data?): Long? {
        return data?.items
            ?.filter { it.isRunning }
            ?.minOfOrNull { MINUTE_MS - it.todayMs.coerceAtLeast(0) % MINUTE_MS }
            // Small margin so the shown minute has surely changed when the widget reloads.
            ?.plus(REFRESH_MARGIN_MS)
    }

    private fun scheduleRefresh(context: Context, delayMs: Long?) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, WidgetGoalsProvider::class.java).setAction(REFRESH_ACTION)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_REFRESH,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (delayMs == null) {
            alarmManager.cancel(pendingIntent)
            return
        }
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        // Non-waking: nothing refreshes while the screen is off, a missed refresh runs when it turns on.
        // Exact when allowed (the app asks for it for goal notifications), so "40m" turns into "41m" on time.
        val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        runCatching {
            if (canBeExact) {
                alarmManager.setExact(AlarmManager.ELAPSED_REALTIME, triggerAt, pendingIntent)
            } else {
                // Without the "Alarms & reminders" permission the system may deliver this
                // up to ~75% of the delay late (a shorter setWindow() is not honoured either).
                alarmManager.set(AlarmManager.ELAPSED_REALTIME, triggerAt, pendingIntent)
            }
        }.onFailure {
            Timber.e(it)
            alarmManager.set(AlarmManager.ELAPSED_REALTIME, triggerAt, pendingIntent)
        }
    }

    companion object {
        const val TYPE_ID_EXTRA =
            "com.example.util.simpletimetracker.feature_widget.goals.typeIdExtra"
        const val START_EARLIER_EXTRA =
            "com.example.util.simpletimetracker.feature_widget.goals.startEarlierExtra"
        private const val ITEM_CLICK_ACTION =
            "com.example.util.simpletimetracker.feature_widget.goals.ITEM_CLICK_ACTION"
        private const val REFRESH_ACTION =
            "com.example.util.simpletimetracker.feature_widget.goals.REFRESH_ACTION"

        private const val REQUEST_ADD = 1_000_001
        private const val REQUEST_OPEN = 1_000_002
        private const val REQUEST_REFRESH = 1_000_003
        private const val MINUTE_MS = 60_000L
        private const val REFRESH_MARGIN_MS = 500L
    }
}

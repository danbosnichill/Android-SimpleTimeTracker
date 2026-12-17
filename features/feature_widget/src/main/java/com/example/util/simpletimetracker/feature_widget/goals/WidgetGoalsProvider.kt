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
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.example.util.simpletimetracker.core.extension.allowDiskRead
import com.example.util.simpletimetracker.core.utils.OPEN_GOALS_TAB_EXTRA
import com.example.util.simpletimetracker.core.utils.PendingIntents
import com.example.util.simpletimetracker.feature_widget.R
import com.example.util.simpletimetracker.feature_widget.common.WidgetTypeClickManager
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
        context?.let { scheduleRefresh(it, data = null) }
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
            scheduleRefresh(context, data)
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

                // Pencil button and header: open the app on the goals screen (add, edit, archive, reorder).
        getOpenGoalsPendingIntent(context)?.let {
            views.setOnClickPendingIntent(R.id.btnWidgetGoalsManage, it)
            views.setOnClickPendingIntent(R.id.containerWidgetGoalsHeader, it)
        }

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

    private fun getOpenGoalsPendingIntent(context: Context): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        // CLEAR_TOP + SINGLE_TOP delivers the extra to an already running MainActivity (onNewIntent).
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        intent.putExtra(OPEN_GOALS_TAB_EXTRA, true)
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Refreshes while a goal runs, so its time stays at most ~3 minutes behind:
     * - screen on: when the next whole minute is reached ("40m" -> "41m"),
     * - screen off: every ~3 minutes, nobody sees the widget, fewer wake ups.
     * Wake up alarms: some devices hold non-wake up alarms back until the app is opened.
     * Nothing is scheduled when no goal is running.
     */
    private fun scheduleRefresh(context: Context, data: WidgetGoalsDataInteractor.Data?) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, WidgetGoalsProvider::class.java).setAction(REFRESH_ACTION)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_REFRESH,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val nextMinuteMs = data?.items
            ?.filter { it.isRunning }
            ?.minOfOrNull { MINUTE_MS - it.todayMs.coerceAtLeast(0) % MINUTE_MS }
        if (nextMinuteMs == null) {
            alarmManager.cancel(pendingIntent)
            return
        }

        val isScreenOn = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        // Exact when allowed (the app asks for it for goal notifications). Otherwise the system
        // may deliver up to ~75% of the delay late, so the screen off delay is shorter.
        val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        val extraMinutes = when {
            isScreenOn -> 0
            canBeExact -> SCREEN_OFF_EXTRA_MINUTES_EXACT
            else -> SCREEN_OFF_EXTRA_MINUTES_INEXACT
        }
        // Small margin so the shown minute has surely changed when the widget reloads.
        val delayMs = nextMinuteMs + extraMinutes * MINUTE_MS + REFRESH_MARGIN_MS
        val triggerAt = SystemClock.elapsedRealtime() + delayMs

        runCatching {
            if (canBeExact) {
                alarmManager.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            }
        }.onFailure {
            Timber.e(it)
            alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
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

        private const val REQUEST_OPEN = 1_000_002
        private const val REQUEST_REFRESH = 1_000_003
        private const val MINUTE_MS = 60_000L
        private const val REFRESH_MARGIN_MS = 500L
        private const val SCREEN_OFF_EXTRA_MINUTES_EXACT = 2L // Every ~3 minutes.
        private const val SCREEN_OFF_EXTRA_MINUTES_INEXACT = 1L // Every ~2 minutes, may be ~75% late.
    }
}

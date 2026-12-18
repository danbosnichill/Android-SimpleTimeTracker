package com.example.util.simpletimetracker.feature_widget.goals

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.example.util.simpletimetracker.core.mapper.ColorMapper
import com.example.util.simpletimetracker.core.mapper.IconMapper
import com.example.util.simpletimetracker.feature_views.viewData.RecordTypeIcon
import com.example.util.simpletimetracker.feature_widget.R
import javax.inject.Inject

class WidgetGoalsViewsRenderer @Inject constructor(
    private val iconMapper: IconMapper,
    private val colorMapper: ColorMapper,
) {

    fun getRow(
        context: Context,
        item: WidgetGoalsDataInteractor.Item,
        isDarkTheme: Boolean,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_goals_item)
        val color = colorMapper.mapToColorInt(item.color, isDarkTheme)

        setIcon(views, item.icon, color)
        views.setTextViewText(R.id.tvWidgetGoalName, item.name)

        // Target and progress.
        val target = item.targetMs
        if (target != null && target > 0) {
            val progress = (item.todayMs * 100 / target).coerceIn(0, 100).toInt()
            views.setViewVisibility(R.id.pbWidgetGoal, View.VISIBLE)
            views.setProgressBar(R.id.pbWidgetGoal, 100, progress, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val barColor = ensureBarLuminance(color)
                views.setColorStateList(R.id.pbWidgetGoal, "setProgressTintList", ColorStateList.valueOf(barColor))
            }
            val targetText = if (item.isReached) {
                "✓ " + context.getString(R.string.widget_goals_reached)
            } else {
                context.getString(R.string.widget_goals_of_target, formatDuration(target))
            }
            views.setTextViewText(R.id.tvWidgetGoalTarget, targetText)
            views.setViewVisibility(R.id.tvWidgetGoalTarget, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.pbWidgetGoal, View.GONE)
            views.setTextViewText(R.id.tvWidgetGoalTarget, context.getString(R.string.widget_goals_no_target))
            views.setViewVisibility(R.id.tvWidgetGoalTarget, View.VISIBLE)
        }

        // Time spent today, always as "40m" / "1h 05m". While running, WidgetGoalsProvider
        // refreshes the widget when the next whole minute is reached.
        views.setTextViewText(R.id.tvWidgetGoalTime, formatDuration(item.todayMs))
        if (item.isRunning) {
            views.setImageViewResource(R.id.ivWidgetGoalAction, R.drawable.ic_widget_goal_stop)
            views.setInt(R.id.containerWidgetGoalItem, "setBackgroundResource", R.drawable.bg_widget_goal_row_running)
        } else {
            views.setImageViewResource(R.id.ivWidgetGoalAction, R.drawable.ic_widget_goal_play)
            views.setInt(R.id.containerWidgetGoalItem, "setBackgroundResource", R.drawable.bg_widget_goal_row)
        }

        // Click goes to the ListView's pending intent template in WidgetGoalsProvider.
        val fillInIntent = Intent().putExtra(WidgetGoalsProvider.TYPE_ID_EXTRA, item.id)
        views.setOnClickFillInIntent(R.id.containerWidgetGoalItem, fillInIntent)
        // A child's fill-in intent wins over the row's: opens the "start earlier" dialog instead.
        val earlierIntent = Intent()
            .putExtra(WidgetGoalsProvider.TYPE_ID_EXTRA, item.id)
            .putExtra(WidgetGoalsProvider.START_EARLIER_EXTRA, true)
        views.setOnClickFillInIntent(R.id.ivWidgetGoalEarlier, earlierIntent)

        return views
    }

    // Resources + tints only: launchers may keep showing a stale bitmap in collection rows.
    private fun setIcon(
        views: RemoteViews,
        icon: String,
        color: Int,
    ) {
        views.setInt(R.id.ivWidgetGoalIconBackground, "setColorFilter", color)
        when (val mapped = iconMapper.mapIcon(icon)) {
            is RecordTypeIcon.Image -> {
                views.setImageViewResource(R.id.ivWidgetGoalIcon, mapped.iconId)
                views.setInt(R.id.ivWidgetGoalIcon, "setColorFilter", Color.WHITE)
                views.setViewVisibility(R.id.ivWidgetGoalIcon, View.VISIBLE)
                views.setViewVisibility(R.id.tvWidgetGoalIconText, View.GONE)
            }
            is RecordTypeIcon.Text -> {
                views.setTextViewText(R.id.tvWidgetGoalIconText, mapped.text)
                views.setViewVisibility(R.id.tvWidgetGoalIconText, View.VISIBLE)
                views.setViewVisibility(R.id.ivWidgetGoalIcon, View.GONE)
            }
        }
    }

    companion object {
        // The empty track is a dark groove (luminance under ~0.05, even on the highlighted
        // running row); 0.22 keeps the fill at least ~2.7:1 brighter than it.
        private const val MIN_BAR_LUMINANCE = 0.22

        fun formatDuration(ms: Long): String {
            val totalMinutes = ms.coerceAtLeast(0) / 60_000
            val hours = totalMinutes / 60
            val minutes = totalMinutes % 60
            return if (hours > 0) {
                String.format("%dh %02dm", hours, minutes)
            } else {
                "${minutes}m"
            }
        }
    }

    /**
     * Dark colors (purple, indigo, brown...) have about the same luminance as the bar's
     * empty track, so in grayscale (e.g. bedtime mode) the filled part disappears.
     * Blend them toward white until the fill clearly stands out by brightness alone.
     */
    private fun ensureBarLuminance(color: Int): Int {
        var result = color
        var step = 0
        while (ColorUtils.calculateLuminance(result) < MIN_BAR_LUMINANCE && step < 10) {
            step++
            result = ColorUtils.blendARGB(color, Color.WHITE, step * 0.1f)
        }
        return result
    }
}

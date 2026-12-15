package com.example.util.simpletimetracker.feature_widget.goals

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.util.simpletimetracker.feature_widget.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import javax.inject.Inject

/**
 * Supplies the scrollable list of goal rows for [WidgetGoalsProvider].
 */
@AndroidEntryPoint
class WidgetGoalsService : RemoteViewsService() {

    @Inject
    lateinit var dataInteractor: WidgetGoalsDataInteractor

    @Inject
    lateinit var renderer: WidgetGoalsViewsRenderer

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return WidgetGoalsRemoteViewsFactory(
            context = applicationContext,
            dataInteractor = dataInteractor,
            renderer = renderer,
        )
    }
}

private class WidgetGoalsRemoteViewsFactory(
    private val context: Context,
    private val dataInteractor: WidgetGoalsDataInteractor,
    private val renderer: WidgetGoalsViewsRenderer,
) : RemoteViewsService.RemoteViewsFactory {

    private var data: WidgetGoalsDataInteractor.Data? = null

    override fun onCreate() {
        // Data is loaded in onDataSetChanged.
    }

    // Called on a binder thread, blocking here is allowed.
    override fun onDataSetChanged() {
        data = runBlocking {
            runCatching { dataInteractor.load() }
                .onFailure { Timber.e(it) }
                .getOrNull()
        }
    }

    override fun onDestroy() {
        data = null
    }

    override fun getCount(): Int = data?.items?.size ?: 0

    override fun getViewAt(position: Int): RemoteViews {
        val current = data
        val item = current?.items?.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_goals_item)
        return renderer.getRow(context, item, current.isDarkTheme)
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        return data?.items?.getOrNull(position)?.id ?: position.toLong()
    }

    override fun hasStableIds(): Boolean = true
}

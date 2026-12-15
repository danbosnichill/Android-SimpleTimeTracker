package com.example.util.simpletimetracker.ui

import android.content.Intent
import android.view.LayoutInflater
import androidx.activity.viewModels
import com.example.util.simpletimetracker.core.base.BaseActivity
import com.example.util.simpletimetracker.core.manager.ThemeManager
import com.example.util.simpletimetracker.core.provider.ContextProvider
import com.example.util.simpletimetracker.feature_views.extension.visible
import com.example.util.simpletimetracker.navigation.Router
import com.example.util.simpletimetracker.navigation.params.screen.QuickGoalDialogParams
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.example.util.simpletimetracker.databinding.MainActivityBinding as Binding

@AndroidEntryPoint
class MainActivity : BaseActivity<Binding>() {

    override val inflater: (LayoutInflater) -> Binding = Binding::inflate

    @Inject
    override lateinit var themeManager: ThemeManager

    @Inject
    override lateinit var contextProvider: ContextProvider

    @Inject
    lateinit var router: Router

    private val viewModel: MainActivityViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        router.bind(this)
        viewModel.onVisible()
    }

    override fun initUi() {
        router.bind(this)
        router.onCreate(this)
        handleQuickGoalIntent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleQuickGoalIntent()
    }

    // Opened from the "+" button on the daily goals widget.
    private fun handleQuickGoalIntent() {
        val intent = intent ?: return
        if (!intent.getBooleanExtra(QuickGoalDialogParams.EXTRA_OPEN_QUICK_GOAL, false)) return
        intent.removeExtra(QuickGoalDialogParams.EXTRA_OPEN_QUICK_GOAL)
        // Post so the navigation graph is ready.
        binding.root.post {
            router.bind(this)
            router.navigate(QuickGoalDialogParams())
        }
    }

    override fun initViewModel() = with(viewModel) {
        progressVisibility.observe { binding.mainProgress.visible = it }
    }
}

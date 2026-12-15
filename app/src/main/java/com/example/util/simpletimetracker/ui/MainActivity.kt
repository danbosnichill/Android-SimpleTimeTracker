package com.example.util.simpletimetracker.ui

import android.content.Intent
import android.view.LayoutInflater
import androidx.activity.viewModels
import androidx.navigation.fragment.NavHostFragment
import com.example.util.simpletimetracker.R
import com.example.util.simpletimetracker.core.base.BaseActivity
import com.example.util.simpletimetracker.core.manager.ThemeManager
import com.example.util.simpletimetracker.core.provider.ContextProvider
import com.example.util.simpletimetracker.core.utils.OPEN_GOALS_TAB_EXTRA
import com.example.util.simpletimetracker.feature_views.extension.visible
import com.example.util.simpletimetracker.navigation.Router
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
    }

    override fun onNewIntent(intent: Intent) {
        // Daily goals widget: close dialogs and screens on top of the main screen,
        // then MainFragment (new intent listener, called from super) shows the goals tab.
        if (intent.getBooleanExtra(OPEN_GOALS_TAB_EXTRA, false)) {
            (supportFragmentManager.findFragmentById(R.id.container) as? NavHostFragment)
                ?.navController
                ?.let { runCatching { it.popBackStack(it.graph.startDestinationId, false) } }
        }
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun initViewModel() = with(viewModel) {
        progressVisibility.observe { binding.mainProgress.visible = it }
    }
}

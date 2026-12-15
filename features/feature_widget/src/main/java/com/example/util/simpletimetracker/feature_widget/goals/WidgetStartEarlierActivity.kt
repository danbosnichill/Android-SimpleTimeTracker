package com.example.util.simpletimetracker.feature_widget.goals

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.util.simpletimetracker.feature_widget.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Date
import javax.inject.Inject
import com.example.util.simpletimetracker.feature_widget.databinding.WidgetStartEarlierActivityBinding as Binding

/**
 * Dialog over the home screen: "I started this goal X minutes ago".
 * Opened from the clock button on a daily goals widget row.
 */
@AndroidEntryPoint
class WidgetStartEarlierActivity : AppCompatActivity() {

    @Inject
    lateinit var interactor: WidgetStartEarlierInteractor

    private lateinit var binding: Binding
    private var isSaving = false
    private val typeId: Long get() = intent?.getLongExtra(EXTRA_TYPE_ID, 0L) ?: 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = Binding.inflate(layoutInflater)
        setContentView(binding.root)
        setFinishOnTouchOutside(true)
        // Show the keyboard only when the custom field is tapped.
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)

        initUi()
        loadInfo()
    }

    private fun initUi() = with(binding) {
        listOf(
            btnStartEarlier5 to 5,
            btnStartEarlier10 to 10,
            btnStartEarlier15 to 15,
            btnStartEarlier30 to 30,
        ).forEach { (button, minutes) ->
            button.text = getString(R.string.start_earlier_minutes, minutes)
            button.setOnClickListener { save(minutes) }
        }
        etStartEarlierCustom.doAfterTextChanged {
            btnStartEarlierCustom.isEnabled = getCustomMinutes() != null
        }
        etStartEarlierCustom.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                getCustomMinutes()?.let(::save)
                true
            } else {
                false
            }
        }
        btnStartEarlierCustom.setOnClickListener { getCustomMinutes()?.let(::save) }
        btnStartEarlierCancel.setOnClickListener { finish() }
    }

    private fun loadInfo() = lifecycleScope.launch {
        val info = runCatching { interactor.getInfo(typeId) }
            .onFailure { Timber.e(it) }
            .getOrNull()
        if (info == null) {
            Toast.makeText(this@WidgetStartEarlierActivity, R.string.start_earlier_not_found, Toast.LENGTH_SHORT)
                .show()
            finish()
            return@launch
        }
        binding.tvStartEarlierTitle.text = getString(R.string.start_earlier_title, info.name)
        binding.tvStartEarlierMessage.text = if (info.runningSinceMs != null) {
            val time = DateFormat.getTimeFormat(this@WidgetStartEarlierActivity).format(Date(info.runningSinceMs))
            getString(R.string.start_earlier_running, time)
        } else {
            getString(R.string.start_earlier_question)
        }
    }

    private fun getCustomMinutes(): Int? {
        return binding.etStartEarlierCustom.text?.toString()?.toIntOrNull()
            ?.takeIf { it in WidgetStartEarlierInteractor.MIN_MINUTES..WidgetStartEarlierInteractor.MAX_MINUTES }
    }

    private fun save(minutes: Int) {
        if (isSaving) return
        isSaving = true
        lifecycleScope.launch {
            val info = runCatching { interactor.getInfo(typeId) }.getOrNull()
            val saved = runCatching { interactor.startEarlier(typeId, minutes) }
                .onFailure { Timber.e(it) }
                .getOrDefault(false)
            val message = if (saved && info != null) {
                getString(R.string.start_earlier_started, info.name, minutes)
            } else {
                getString(R.string.start_earlier_not_found)
            }
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_TYPE_ID = "com.example.util.simpletimetracker.feature_widget.goals.startEarlierTypeId"

        fun getStartIntent(context: Context, typeId: Long): Intent {
            return Intent(context, WidgetStartEarlierActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra(EXTRA_TYPE_ID, typeId)
            }
        }
    }
}

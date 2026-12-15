package com.example.util.simpletimetracker.feature_dialogs.quickGoal.view

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import com.example.util.simpletimetracker.core.base.BaseBottomSheetFragment
import com.example.util.simpletimetracker.core.extension.observeOnce
import com.example.util.simpletimetracker.core.extension.setSkipCollapsed
import com.example.util.simpletimetracker.core.extension.showKeyboard
import com.example.util.simpletimetracker.core.utils.getNavBarAndKeyboardInsetsBottom
import com.example.util.simpletimetracker.feature_dialogs.R
import com.example.util.simpletimetracker.feature_dialogs.quickGoal.viewModel.QuickGoalViewModel
import com.example.util.simpletimetracker.feature_views.extension.setOnClick
import com.example.util.simpletimetracker.navigation.params.screen.ARGS_PARAMS
import com.example.util.simpletimetracker.navigation.params.screen.QuickGoalDialogParams
import dagger.hilt.android.AndroidEntryPoint
import com.example.util.simpletimetracker.feature_dialogs.databinding.QuickGoalArchivedItemBinding
import com.example.util.simpletimetracker.feature_dialogs.databinding.QuickGoalDialogFragmentBinding as Binding

@AndroidEntryPoint
class QuickGoalDialogFragment : BaseBottomSheetFragment<Binding>() {

    override val inflater: (LayoutInflater, ViewGroup?, Boolean) -> Binding = Binding::inflate

    private val viewModel: QuickGoalViewModel by viewModels()

    override fun initDialog() {
        setSkipCollapsed()
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    // Keep Save visible above the keyboard.
    override fun getBottomInset(insets: WindowInsetsCompat): Int {
        return insets.getNavBarAndKeyboardInsetsBottom()
    }

    override fun initUi(): Unit = with(binding) {
        val titleRes = if (viewModel.isEditMode) R.string.quick_goal_title_edit else R.string.quick_goal_title_new
        tvQuickGoalTitle.setText(titleRes)
        containerQuickGoalEditButtons.isVisible = viewModel.isEditMode
        tvQuickGoalAutoStyleHint.isVisible = !viewModel.isEditMode
    }

    override fun initUx(): Unit = with(binding) {
        etQuickGoalName.doAfterTextChanged { viewModel.onNameChange(it?.toString().orEmpty()) }
        etQuickGoalMinutes.doAfterTextChanged { viewModel.onMinutesChange(it?.toString().orEmpty()) }
        etQuickGoalMinutes.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                viewModel.onSaveClick()
                true
            } else {
                false
            }
        }
        btnQuickGoalSave.setOnClick(viewModel::onSaveClick)
        btnQuickGoalArchive.setOnClick(viewModel::onArchiveClick)
        btnQuickGoalMoreOptions.setOnClick(viewModel::onMoreOptionsClick)
    }

    override fun initViewModel(): Unit = with(viewModel) {
        initialState.observeOnce(viewLifecycleOwner) {
            // Current values (not the initial ones) so edits survive a configuration change.
            val name = currentName
            val minutes = currentMinutes
            binding.etQuickGoalName.setText(name)
            binding.etQuickGoalName.setSelection(name.length)
            binding.etQuickGoalMinutes.setText(minutes)
            if (!isEditMode) showKeyboard(binding.etQuickGoalName)
        }
        preview.observe { data ->
            with(binding.previewQuickGoal) {
                itemName = data.name.ifBlank { getString(R.string.quick_goal_description_hint) }
                itemIcon = data.icon
                itemColor = data.color
                itemIconColor = data.iconColor
            }
        }
        saveEnabled.observe { binding.btnQuickGoalSave.isEnabled = it }
        archivedMatches.observe(::setArchivedMatches)
        close.observeOnce(viewLifecycleOwner) { dismiss() }
    }

    private fun setArchivedMatches(matches: List<QuickGoalViewModel.ArchivedMatch>) = with(binding) {
        containerQuickGoalArchivedList.removeAllViews()
        containerQuickGoalArchivedMatches.isVisible = matches.isNotEmpty()
        matches.forEach { match ->
            val item = QuickGoalArchivedItemBinding.inflate(layoutInflater, containerQuickGoalArchivedList, true)
            item.containerQuickGoalArchivedIcon.backgroundTintList = ColorStateList.valueOf(match.color)
            item.ivQuickGoalArchivedIcon.itemIcon = match.icon
            item.ivQuickGoalArchivedIcon.itemIconColor = match.iconColor
            item.tvQuickGoalArchivedName.text = match.name
            item.tvQuickGoalArchivedTarget.isVisible = match.targetMinutes != null
            match.targetMinutes?.let {
                item.tvQuickGoalArchivedTarget.text = getString(R.string.quick_goal_archived_target, it.toInt())
            }
            item.btnQuickGoalArchivedRestore.setOnClick { viewModel.onRestoreArchivedClick(match.id) }
        }
    }

    companion object {
        fun createBundle(data: QuickGoalDialogParams) = Bundle().apply {
            putParcelable(ARGS_PARAMS, data)
        }
    }
}

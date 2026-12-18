package com.example.util.simpletimetracker.feature_dialogs.quickGoal.viewModel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.util.simpletimetracker.core.base.BaseViewModel
import com.example.util.simpletimetracker.core.base.SingleLiveEvent
import com.example.util.simpletimetracker.core.extension.set
import com.example.util.simpletimetracker.core.extension.toParams
import com.example.util.simpletimetracker.core.interactor.AutoGoalStyleInteractor
import com.example.util.simpletimetracker.core.interactor.GoalNameMatcher
import com.example.util.simpletimetracker.core.interactor.SnackBarMessageNavigationInteractor
import com.example.util.simpletimetracker.core.mapper.ColorMapper
import com.example.util.simpletimetracker.core.mapper.IconMapper
import com.example.util.simpletimetracker.domain.category.interactor.RecordTypeCategoryInteractor
import com.example.util.simpletimetracker.domain.color.model.AppColor
import com.example.util.simpletimetracker.domain.daysOfWeek.model.DayOfWeek
import com.example.util.simpletimetracker.domain.notifications.interactor.UpdateExternalViewsInteractor
import com.example.util.simpletimetracker.domain.prefs.interactor.PrefsInteractor
import com.example.util.simpletimetracker.domain.record.interactor.RemoveRunningRecordMediator
import com.example.util.simpletimetracker.domain.record.interactor.RunningRecordInteractor
import com.example.util.simpletimetracker.domain.record.interactor.UpdateRunningRecordsInteractor
import com.example.util.simpletimetracker.domain.recordType.interactor.RecordTypeGoalInteractor
import com.example.util.simpletimetracker.domain.recordType.interactor.RecordTypeInteractor
import com.example.util.simpletimetracker.domain.recordType.model.RecordType
import com.example.util.simpletimetracker.domain.recordType.model.RecordTypeGoal
import com.example.util.simpletimetracker.feature_dialogs.R
import com.example.util.simpletimetracker.feature_views.viewData.ColorStyle
import com.example.util.simpletimetracker.feature_views.viewData.RecordTypeIcon
import com.example.util.simpletimetracker.navigation.Router
import com.example.util.simpletimetracker.navigation.params.screen.ARGS_PARAMS
import com.example.util.simpletimetracker.navigation.params.screen.ChangeRecordTypeParams
import com.example.util.simpletimetracker.navigation.params.screen.QuickGoalDialogParams
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class QuickGoalViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val router: Router,
    private val recordTypeInteractor: RecordTypeInteractor,
    private val recordTypeGoalInteractor: RecordTypeGoalInteractor,
    private val recordTypeCategoryInteractor: RecordTypeCategoryInteractor,
    private val runningRecordInteractor: RunningRecordInteractor,
    private val removeRunningRecordMediator: RemoveRunningRecordMediator,
    private val externalViewsInteractor: UpdateExternalViewsInteractor,
    private val autoGoalStyleInteractor: AutoGoalStyleInteractor,
    private val snackBarMessageNavigationInteractor: SnackBarMessageNavigationInteractor,
    private val updateRunningRecordsInteractor: UpdateRunningRecordsInteractor,
    private val prefsInteractor: PrefsInteractor,
    private val iconMapper: IconMapper,
    private val colorMapper: ColorMapper,
    private val goalNameMatcher: GoalNameMatcher,
) : BaseViewModel() {

    private val params: QuickGoalDialogParams =
        savedStateHandle[ARGS_PARAMS] ?: QuickGoalDialogParams()
    private val typeId: Long = params.typeId
    val isEditMode: Boolean = typeId != 0L

    /** Emitted once data is loaded; the fragment then fills the fields from [currentName]/[currentMinutes]. */
    val initialState: LiveData<InitialState> = MutableLiveData()
    val currentName: String get() = name
    val currentMinutes: String get() = minutesText
    val preview: LiveData<Preview> = MutableLiveData()
    val saveEnabled: LiveData<Boolean> = MutableLiveData(true)
    val close: SingleLiveEvent<Unit> = SingleLiveEvent()
    /** New goals only: archived goals with a similar name, closest first, at most 3. */
    val archivedMatches: LiveData<List<ArchivedMatch>> = MutableLiveData(emptyList())

    private var name: String = ""
    private var minutesText: String = ""
    private var icon: String = ""
    private var color: AppColor = AppColor(colorId = 6, colorInt = "", gradient = null)
    private var existingType: RecordType? = null
    private var existingDailyGoal: RecordTypeGoal? = null
    private var usedIcons: Set<String> = emptySet()
    private var previewJob: Job? = null
    private var archivedTypes: List<RecordType> = emptyList()

    init {
        viewModelScope.launch { initialize() }
    }

    fun onNameChange(text: String) {
        if (text == name) return
        name = text
        // The icon always follows the description (new and edited goals), the color is kept.
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(PREVIEW_DEBOUNCE_MS)
            icon = withContext(Dispatchers.Default) { autoGoalStyleInteractor.pickIcon(text, usedIcons) }
            updatePreview()
            updateArchivedMatches()
        }
    }

    // Brings back an archived goal with its history, icon, color and daily target, instead of a new one.
    fun onRestoreArchivedClick(id: Long) {
        if (isEditMode) return
        val type = archivedTypes.firstOrNull { it.id == id } ?: return
        saveEnabled.set(false)
        viewModelScope.launch {
            previewJob?.cancel()
            recordTypeInteractor.restore(id)
            externalViewsInteractor.onRestoreFromArchive(RecordTypeGoal.IdData.Type(id))
            updateRunningRecordsInteractor.sendFullUpdate()
            snackBarMessageNavigationInteractor.showMessage(R.string.quick_goal_restored, type.name)
            close.set(Unit)
        }
    }

    fun onMinutesChange(text: String) {
        minutesText = text
    }

    fun onSaveClick() {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            snackBarMessageNavigationInteractor.showMessage(R.string.quick_goal_empty_name)
            return
        }
        saveEnabled.set(false)
        viewModelScope.launch {
            previewJob?.cancel()
            val targetSeconds = minutesText.trim().toLongOrNull()
                ?.coerceIn(0, MAX_MINUTES)
                ?.times(60)
                ?: 0L
            // Explicit "0" (not blank) = no goal today: the widget hides the activity.
            val isNoGoalToday = minutesText.trim().toLongOrNull() == 0L
            if (isEditMode) {
                saveExisting(trimmedName, targetSeconds, isNoGoalToday)
            } else {
                saveNew(trimmedName, targetSeconds, isNoGoalToday)
            }
            updateRunningRecordsInteractor.sendFullUpdate()
            close.set(Unit)
        }
    }

    // Same as the full editor: archived goals can be restored or deleted in Settings > Archive.
    fun onArchiveClick() {
        if (!isEditMode) return
        saveEnabled.set(false)
        viewModelScope.launch {
            recordTypeInteractor.archive(typeId)
            runningRecordInteractor.get(typeId)?.let { removeRunningRecordMediator.removeWithRecordAdd(it) }
            externalViewsInteractor.onTypeArchive(typeId)
            updateRunningRecordsInteractor.sendFullUpdate()
            snackBarMessageNavigationInteractor.showArchiveMessage(R.string.quick_goal_archived)
            close.set(Unit)
        }
    }

    fun onMoreOptionsClick() {
        val type = existingType ?: return
        viewModelScope.launch {
            val isDarkTheme = prefsInteractor.getDarkMode()
            // Close this dialog first so the main screen can navigate to the full editor.
            router.back()
            router.navigate(
                ChangeRecordTypeParams.Change(
                    transitionName = "",
                    id = type.id,
                    sizePreview = ChangeRecordTypeParams.SizePreview(),
                    preview = ChangeRecordTypeParams.Change.Preview(
                        name = type.name,
                        iconId = iconMapper.mapIcon(type.icon).toParams(),
                        color = colorMapper.mapToColorStyle(type.color, isDarkTheme).toParams(),
                    ),
                ),
            )
        }
    }

    private suspend fun initialize() {
        if (isEditMode) {
            val type = recordTypeInteractor.get(typeId)
            if (type == null) {
                close.set(Unit)
                return
            }
            existingType = type
            existingDailyGoal = findDailyGoal(typeId)
            name = type.name
            color = type.color
            usedIcons = recordTypeInteractor.getAll().filter { it.id != type.id }.map(RecordType::icon).toSet()
            icon = withContext(Dispatchers.Default) { autoGoalStyleInteractor.pickIcon(name, usedIcons) }
            minutesText = existingDailyGoal?.type?.value?.div(60)?.toString()
                ?: "0".takeIf { typeId in prefsInteractor.getNoGoalTodayTypes() }
                    .orEmpty()
        } else {
            val existing = recordTypeInteractor.getAll()
            archivedTypes = existing.filter(RecordType::hidden)
            usedIcons = existing.map(RecordType::icon).toSet()
            icon = withContext(Dispatchers.Default) { autoGoalStyleInteractor.pickIcon("", usedIcons) }
            color = autoGoalStyleInteractor.pickColor(existing)
        }
        initialState.set(InitialState(name = name, minutes = minutesText))
        updatePreview()
    }

    private suspend fun saveNew(name: String, targetSeconds: Long, isNoGoalToday: Boolean) {
        // Same inputs as the preview, so the saved icon is the one the user saw.
        val newIcon = withContext(Dispatchers.Default) { autoGoalStyleInteractor.pickIcon(name, usedIcons) }
        val newColor = color
        val id = recordTypeInteractor.add(
            RecordType(
                name = name,
                icon = newIcon,
                color = newColor,
                defaultDuration = 0,
                note = "",
            ),
        )
        if (targetSeconds > 0) {
            recordTypeGoalInteractor.add(newDailyGoal(id, targetSeconds))
        }
        // Before the widget update below, so a new "0 minutes" goal never shows up there.
        prefsInteractor.setNoGoalToday(id, isNoGoalToday)
        externalViewsInteractor.onTypeAddOrChange(
            typeId = id,
            initialCategories = emptySet(),
            removedCategories = emptySet(),
            removedGoalIds = emptyList(),
        )
    }

    private suspend fun saveExisting(name: String, targetSeconds: Long, isNoGoalToday: Boolean) {
        val type = existingType ?: return
        val newIcon = withContext(Dispatchers.Default) { autoGoalStyleInteractor.pickIcon(name, usedIcons) }
        recordTypeInteractor.add(type.copy(name = name, icon = newIcon))

        val removedGoalIds = mutableListOf<Long>()
        val currentGoal = existingDailyGoal
        when {
            targetSeconds > 0 && currentGoal != null -> {
                recordTypeGoalInteractor.add(
                    currentGoal.copy(type = RecordTypeGoal.Type.Duration(targetSeconds)),
                )
            }
            targetSeconds > 0 -> {
                recordTypeGoalInteractor.add(newDailyGoal(type.id, targetSeconds))
            }
            currentGoal != null -> {
                recordTypeGoalInteractor.remove(currentGoal.id)
                removedGoalIds += currentGoal.id
            }
        }
        // Before the widget update below.
        prefsInteractor.setNoGoalToday(type.id, isNoGoalToday)

        externalViewsInteractor.onTypeAddOrChange(
            typeId = type.id,
            initialCategories = recordTypeCategoryInteractor.getCategories(type.id),
            removedCategories = emptySet(),
            removedGoalIds = removedGoalIds,
        )
    }

    private suspend fun findDailyGoal(typeId: Long): RecordTypeGoal? {
        return recordTypeGoalInteractor.getByType(typeId).firstOrNull {
            it.range is RecordTypeGoal.Range.Daily &&
                it.type is RecordTypeGoal.Type.Duration &&
                it.subtype is RecordTypeGoal.Subtype.Goal
        }
    }

    private fun newDailyGoal(typeId: Long, targetSeconds: Long): RecordTypeGoal {
        return RecordTypeGoal(
            idData = RecordTypeGoal.IdData.Type(typeId),
            range = RecordTypeGoal.Range.Daily,
            type = RecordTypeGoal.Type.Duration(targetSeconds),
            subtype = RecordTypeGoal.Subtype.Goal,
            daysOfWeek = DayOfWeek.entries.toSet(),
        )
    }

    private suspend fun updateArchivedMatches() {
        if (isEditMode || archivedTypes.isEmpty()) return
        val matches = withContext(Dispatchers.Default) {
            goalNameMatcher.findClosest(name, archivedTypes, RecordType::name)
        }
        val isDarkTheme = prefsInteractor.getDarkMode()
        archivedMatches.set(
            matches.map { (type, _) ->
                ArchivedMatch(
                    id = type.id,
                    name = type.name,
                    icon = iconMapper.mapIcon(type.icon),
                    color = colorMapper.mapToColorInt(type.color, isDarkTheme),
                    iconColor = colorMapper.toIconColor(isDarkTheme),
                    targetMinutes = findDailyGoal(type.id)?.type?.value?.div(60),
                )
            },
        )
    }

    private fun updatePreview() = viewModelScope.launch {
        val isDarkTheme = prefsInteractor.getDarkMode()
        preview.set(
            Preview(
                name = name,
                icon = iconMapper.mapIcon(icon),
                color = colorMapper.mapToColorStyle(color, isDarkTheme),
                iconColor = colorMapper.toIconColor(isDarkTheme),
            ),
        )
    }

    data class InitialState(
        val name: String,
        val minutes: String,
    )

    data class ArchivedMatch(
        val id: Long,
        val name: String,
        val icon: RecordTypeIcon,
        val color: Int,
        val iconColor: Int,
        val targetMinutes: Long?,
    )

    data class Preview(
        val name: String,
        val icon: RecordTypeIcon,
        val color: ColorStyle,
        val iconColor: Int,
    )

    companion object {
        private const val PREVIEW_DEBOUNCE_MS = 250L
        private const val MAX_MINUTES = 24L * 60L
    }
}

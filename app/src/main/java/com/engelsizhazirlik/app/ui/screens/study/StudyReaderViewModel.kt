package com.engelsizhazirlik.app.ui.screens.study

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.engelsizhazirlik.app.audio.StudyTtsPlayer
import com.engelsizhazirlik.app.audio.StudyTtsState
import com.engelsizhazirlik.app.data.local.SectionDao
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StudyReaderViewModel @Inject constructor(
    private val sectionDao: SectionDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val ttsPlayer: StudyTtsPlayer
) : ViewModel() {

    private val _section = MutableStateFlow<SectionEntity?>(null)
    val section: StateFlow<SectionEntity?> = _section.asStateFlow()

    val ttsState: StateFlow<StudyTtsState> = ttsPlayer.state.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StudyTtsState()
    )

    fun loadSection(sectionId: String) {
        viewModelScope.launch {
            _section.value = sectionDao.getSectionById(sectionId)
            val rate = preferencesRepository.getSettingsOnce().ttsSpeed
            ttsPlayer.ensureInitialized()
            ttsPlayer.setSpeed(rate)
        }
    }

    fun playFromBeginning() {
        val sec = _section.value ?: return
        val text = sec.studyContentSpoken.ifBlank { sec.studyContentDisplay }
        ttsPlayer.startFromBeginning(text, ttsState.value.speechRate)
    }

    fun pause() = ttsPlayer.pause(autoPausedByFocus = false)

    fun resume() = ttsPlayer.resume()

    fun stop() = ttsPlayer.stop()

    fun adjustSpeed(delta: Float) {
        val next = (ttsState.value.speechRate + delta).coerceIn(0.75f, 2.5f)
        ttsPlayer.setSpeed(next)
        viewModelScope.launch {
            preferencesRepository.setTtsSpeed(next)
        }
    }

    fun onAccessibilityFocusMoved() {
        ttsPlayer.onAccessibilityFocusChanged()
    }

    fun onLifecyclePaused() {
        ttsPlayer.onLifecyclePause()
    }

    override fun onCleared() {
        ttsPlayer.shutdown()
        super.onCleared()
    }
}

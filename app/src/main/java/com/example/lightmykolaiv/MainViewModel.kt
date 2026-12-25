package com.example.lightmykolaiv

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

class MainViewModel(application: Application) : AndroidViewModel(application) {
    // 1. ЛОГИКА ТЕМЫ
    private val _currentTheme = MutableStateFlow<AppTheme>(AppTheme.DARK)
    val currentTheme: StateFlow<AppTheme> = _currentTheme.asStateFlow()

    fun setTheme(theme: AppTheme) {
        _currentTheme.value = theme
        saveToPrefs("theme", theme.name)
    }

    // 2. ЛОГИКА УВЕДОМЛЕНИЙ
    private val _notificationsEnabled = MutableStateFlow(true)
    val notificationsEnabled = _notificationsEnabled.asStateFlow()

    private val _minutesBeforeOff = MutableStateFlow(15)
    val minutesBeforeOff = _minutesBeforeOff.asStateFlow()

    private val _minutesBeforeOn = MutableStateFlow(5)
    val minutesBeforeOn = _minutesBeforeOn.asStateFlow()

    // Методы обновления с мгновенным сохранением
    fun setNotificationsEnabled(enabled: Boolean) {
        _notificationsEnabled.value = enabled
        saveToPrefs("notifications_enabled", enabled)
        syncAlerts()
    }

    fun setMinutesBeforeOff(minutes: Int) {
        _minutesBeforeOff.value = minutes
        saveToPrefs("mins_off", minutes)
        syncAlerts()
    }

    fun setMinutesBeforeOn(minutes: Int) {
        _minutesBeforeOn.value = minutes
        saveToPrefs("mins_on", minutes)
        syncAlerts()
    }

    private val _notifyOnYellow = MutableStateFlow(false)
    val notifyOnYellow = _notifyOnYellow.asStateFlow()

    fun setNotifyOnYellow(enabled: Boolean) {
        _notifyOnYellow.value = enabled
        saveToPrefs("notify_on_yellow", enabled)
        syncAlerts()
    }

    private val _notifyTomorrowSchedule = MutableStateFlow(true)
    val notifyTomorrowSchedule = _notifyTomorrowSchedule.asStateFlow()

    fun setNotifyTomorrowSchedule(enabled: Boolean) {
        _notifyTomorrowSchedule.value = enabled
        saveToPrefs("notify_tomorrow_schedule", enabled)
    }

    private val _notifyEmergencyOutages = MutableStateFlow(true)
    val notifyEmergencyOutages = _notifyEmergencyOutages.asStateFlow()

    fun setNotifyEmergencyOutages(enabled: Boolean) {
        _notifyEmergencyOutages.value = enabled
        saveToPrefs("notify_emergency_outages", enabled)
    }

    // 3. ОСНОВНАЯ ЛОГИКА ГРАФИКА
    private val repository = ScraperRepository(application.applicationContext)
    private val _selectedGroup = MutableStateFlow(1)
    val selectedGroup = _selectedGroup.asStateFlow()
    private val _selectedSubGroup = MutableStateFlow(1)
    val selectedSubGroup = _selectedSubGroup.asStateFlow()
    private val _selectedDay = MutableStateFlow(SelectedDay.TODAY)
    val selectedDay = _selectedDay.asStateFlow()
    private val _schedule = MutableStateFlow(ScheduleStore.load(application) ?: FullSchedule())
    val schedule = _schedule.asStateFlow()
    // Последняя попытка загрузить график не удалась, на экране сохранённые данные (если есть)
    private val _scheduleLoadFailed = MutableStateFlow(false)
    val scheduleLoadFailed = _scheduleLoadFailed.asStateFlow()
    private val _emergencyOutages = MutableStateFlow(ScraperRepository.lastLoadedEmergencyOutages ?: EmergencyOutageState())
    val emergencyOutages = _emergencyOutages.asStateFlow()
    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()
    private val _currentTime = MutableStateFlow(kyivNow())
    val currentTime = _currentTime.asStateFlow()

    val currentQueueKey = combine(selectedGroup, selectedSubGroup) { g, sg -> "$g.$sg" }

    // 4. ПРОВЕРКА ОБНОВЛЕНИЙ
    private val _updateInfo = MutableStateFlow<AppUpdateInfo?>(null)
    val updateInfo = _updateInfo.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog = _showUpdateDialog.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate = _isCheckingUpdate.asStateFlow()

    private val _updateCheckResult = MutableStateFlow<String?>(null)
    val updateCheckResult = _updateCheckResult.asStateFlow()

    private var lastUpdateCheckTimeMs: Long = 0L
    private var dismissedVersion: String? = null

    init {
        val prefs = getApplication<Application>().getSharedPreferences("settings", Context.MODE_PRIVATE)

        // Восстановление всех настроек
        _currentTheme.value = AppTheme.valueOf(prefs.getString("theme", AppTheme.AUTO.name) ?: AppTheme.AUTO.name)
        _selectedGroup.value = prefs.getInt("selected_group", 1)
        _selectedSubGroup.value = prefs.getInt("selected_subgroup", 1)
        _notificationsEnabled.value = prefs.getBoolean("notifications_enabled", true)
        _minutesBeforeOff.value = prefs.getInt("mins_off", 15)
        _minutesBeforeOn.value = prefs.getInt("mins_on", 5)
        _notifyOnYellow.value = prefs.getBoolean("notify_on_yellow", false)
        _notifyTomorrowSchedule.value = prefs.getBoolean("notify_tomorrow_schedule", true)
        _notifyEmergencyOutages.value = prefs.getBoolean("notify_emergency_outages", true)

        refreshSchedule()

        // Запуск фонового процесса уведомлений
        setupNotificationWork()

        // Таймер обновления текущего времени в UI
        viewModelScope.launch {
            while (true) {
                _currentTime.value = kyivNow()
                delay(1000)
            }
        }
        
        // Принудительно обновляем виджет при старте, чтобы он синхронизировался с текущим состоянием
        updateWidget()

        // Фоновая проверка обновлений при старте приложения
        checkForUpdates(isManual = false)
    }

    fun checkForUpdatesOnStart() {
        val nowMs = System.currentTimeMillis()
        if (_isCheckingUpdate.value) return
        // Повторно проверяем при возврате в приложение не чаще чем раз в 5 минут
        if (lastUpdateCheckTimeMs == 0L || nowMs - lastUpdateCheckTimeMs >= 5 * 60 * 1000L) {
            checkForUpdates(isManual = false)
        }
    }

    fun checkForUpdates(isManual: Boolean = false) {
        if (_isCheckingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            if (isManual) {
                _updateCheckResult.value = null
            }
            try {
                val update = UpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
                lastUpdateCheckTimeMs = System.currentTimeMillis()
                _updateInfo.value = update
                if (update != null) {
                    if (isManual || dismissedVersion != update.latestVersion) {
                        _showUpdateDialog.value = true
                    }
                } else {
                    _showUpdateDialog.value = false
                    if (isManual) {
                        _updateCheckResult.value = "Встановлено найновішу версію (v${BuildConfig.VERSION_NAME})"
                    }
                }
            } catch (e: Exception) {
                if (isManual) {
                    _updateCheckResult.value = "Не вдалося перевірити оновлення"
                }
            } finally {
                _isCheckingUpdate.value = false
            }
        }
    }

    fun dismissUpdate() {
        dismissedVersion = _updateInfo.value?.latestVersion
        _showUpdateDialog.value = false
    }

    fun clearUpdateCheckResult() {
        _updateCheckResult.value = null
    }

    // Вспомогательная функция для чистоты кода
    private fun saveToPrefs(key: String, value: Any) {
        val prefs = getApplication<Application>().getSharedPreferences("settings", Context.MODE_PRIVATE)
        with(prefs.edit()) {
            when (value) {
                is String -> putString(key, value)
                is Int -> putInt(key, value)
                is Boolean -> putBoolean(key, value)
            }
            // Замените apply() на commit()!
            commit()
        }
    }
    private fun updateWidget() {
        viewModelScope.launch {
            PowerWidget.refreshAll(getApplication())
        }
    }

    private var alertSyncJob: Job? = null

    // С задержкой: пока двигают слайдер, промежуточные значения не должны вызвать уведомление
    private fun syncAlerts() {
        alertSyncJob?.cancel()
        alertSyncJob = viewModelScope.launch {
            delay(1500)
            withContext(Dispatchers.IO) { OutageAlertScheduler.sync(getApplication()) }
        }
    }

    fun setGroup(group: Int) {
        _selectedGroup.value = group
        saveToPrefs("selected_group", group)
        updateWidget()
        syncAlerts()
    }

    fun setSubGroup(subGroup: Int) {
        _selectedSubGroup.value = subGroup
        saveToPrefs("selected_subgroup", subGroup)
        updateWidget()
        syncAlerts()
    }

    fun setSelectedDay(day: SelectedDay) {
        _selectedDay.value = day
    }

    fun refreshSchedule() {
        viewModelScope.launch {
            _isLoading.value = true
            coroutineScope {
                val scheduleDeferred = async { repository.fetchSchedule() }
                val emergencyDeferred = async { repository.fetchEmergencyOutages() }

                val fetched = scheduleDeferred.await()
                _scheduleLoadFailed.value = fetched == null
                fetched?.let {
                    _schedule.value = it
                    updateWidget()
                    syncAlerts()
                    val queueKey = "${_selectedGroup.value}.${_selectedSubGroup.value}"
                    NotificationWorker.checkAndNotifyTomorrow(getApplication(), it, queueKey)
                }

                val emergency = emergencyDeferred.await()
                if (emergency != null) {
                    _emergencyOutages.value = emergency
                    NotificationWorker.checkAndNotifyEmergencyOutages(getApplication(), emergency)
                } else {
                    _emergencyOutages.update { it.copy(currentOutageQueues = emptySet()) }
                }
            }
            _isLoading.value = false
        }
    }

    companion object {
        fun calculateTimeUntilChange(
            scheduleValue: FullSchedule,
            queueKey: String,
            now: LocalDateTime
        ): TimeUntilChange? {
            val todayDate = now.toLocalDate()
            val tomorrowDate = todayDate.plusDays(1)

            val todayGroup = scheduleValue.getGroup(todayDate, queueKey) ?: return null
            val tomorrowGroup = scheduleValue.getGroup(tomorrowDate, queueKey)

            // Индекс текущего 30-минутного слота (0-47)
            val currentSlotIndex = now.hour * 2 + if (now.minute >= 30) 1 else 0
            val currentStatus = todayGroup.hours.getOrNull(currentSlotIndex)?.status ?: PowerStatus.MAYBE

            val todayHours = todayGroup.hours
            val tomorrowHours = tomorrowGroup?.hours

            var slotsOffset = 1
            var nextStatus = currentStatus

            val maxOffset = if (tomorrowHours != null && tomorrowHours.isNotEmpty()) {
                (48 - currentSlotIndex) + 48
            } else {
                48 - currentSlotIndex
            }

            while (slotsOffset < maxOffset) {
                val checkIndex = currentSlotIndex + slotsOffset
                val statusAtSlot = if (checkIndex < 48) {
                    todayHours[checkIndex].status
                } else {
                    tomorrowHours!![checkIndex - 48].status
                }

                if (statusAtSlot != currentStatus) {
                    nextStatus = statusAtSlot
                    break
                }
                slotsOffset++
            }

            if (nextStatus == currentStatus) {
                nextStatus = when (currentStatus) {
                    PowerStatus.ON -> PowerStatus.OFF
                    PowerStatus.OFF, PowerStatus.SURE_OFF -> PowerStatus.ON
                    PowerStatus.MAYBE -> PowerStatus.ON
                    PowerStatus.POSSIBLE_OUTAGE -> PowerStatus.ON
                }
            }

            val todayStart = todayDate.atStartOfDay()
            val targetTime = todayStart.plusMinutes((currentSlotIndex + slotsOffset) * 30L)
            val duration = Duration.between(now, targetTime)
            val safeDuration = if (duration.isNegative) Duration.ZERO else duration

            val totalSeconds = safeDuration.seconds
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60

            return TimeUntilChange(
                hours,
                minutes,
                seconds,
                nextStatus
            )
        }
    }
    // В MainViewModel.kt
    fun setupNotificationWork() {
        val workRequest = PeriodicWorkRequestBuilder<NotificationWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()

        WorkManager.getInstance(getApplication())
            .enqueueUniquePeriodicWork(
                "power_check",
                ExistingPeriodicWorkPolicy.KEEP, // Не перезапускать, если уже работает
                workRequest
            )
    }
}

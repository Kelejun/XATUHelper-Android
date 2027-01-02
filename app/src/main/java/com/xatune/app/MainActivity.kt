package com.xatune.app

import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.xatune.app.ui.*

class MainActivity : ComponentActivity() {
    private lateinit var helperModel: HelperViewModel
    private fun resolveLaunchDestination(intent: android.content.Intent?): String? {
        if (intent == null) return null
        val extra = intent.getStringExtra("open_page")?.takeIf { it.isNotBlank() }
        if (extra != null) return extra
        val data = intent.data ?: return null
        if (data.scheme != "xatuhelper") return null
        return when (data.host) {
            "timetable" -> "timetable"
            "exam" -> "exams"
            "schedule" -> if (data.getQueryParameter("mode") == "deadlines") "schedule:deadlines" else "schedule:day"
            else -> null
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        helperModel.openDestination(resolveLaunchDestination(intent))
        intent.removeExtra("open_page")
        intent.data = null
    }
    override fun onStart() {
        super.onStart()
        com.xatune.app.platform.SystemCoordinator.clearExpiredClassNotifications(applicationContext)
        if (::helperModel.isInitialized) helperModel.checkUpdates()
    }
    override fun onStop() { if (::helperModel.isInitialized) helperModel.pauseAutomaticUpdates(); super.onStop() }
    override fun onResume() { super.onResume(); if (::helperModel.isInitialized) helperModel.resume() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                (application as HelperApplication).statistics.whileForeground()
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        // Compose owns both palettes. OEM automatic darkening can invert text independently
        // of its container, especially on cached layers during page transitions.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.decorView.isForceDarkAllowed = false
        }
        val model = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = application as HelperApplication
                return HelperViewModel(
                    repository = app.repository,
                    campusRepository = app.campusRepository,
                    updates = app.updates,
                    peerStore = app.peerStore,
                    standaloneStore = app.standaloneStore,
                    scheduleStore = app.scheduleStore,
                    schedulePreferences = app.schedulePreferences,
                    chaoxingController = app.chaoxingController,
                    onLogoutCleanup = {
                        app.xgYjService.clearSession(clearWebStorage = true)
                        app.libraryService.clearSession()
                        app.chaoxingController.clearMemory()
                    },
                    onCasUnbindCleanup = {
                        app.libraryService.clearSession()
                    },
                    freeClassroomService = app.freeClassroomService,
                    updateSchedule = { com.xatune.app.platform.UpdateScheduler.synchronize(application) }
                ) { com.xatune.app.platform.SystemCoordinator.synchronize(application) } as T
            }
        })[HelperViewModel::class.java]
        helperModel = model
        model.openDestination(resolveLaunchDestination(intent)); intent.removeExtra("open_page"); intent.data = null
        val announcements = ViewModelProvider(this)[AnnouncementViewModel::class.java]
        lifecycle.addObserver(announcements)
        val themePreferences = (application as HelperApplication).themePreferences
        setContent {
            val themeConfig by themePreferences.configFlow.collectAsStateWithLifecycle()
            HelperTheme(themeConfig = themeConfig) {
                HelperApp(model, announcements, themePreferences)
            }
        }
    }
}

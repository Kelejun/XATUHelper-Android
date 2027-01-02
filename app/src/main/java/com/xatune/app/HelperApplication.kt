package com.xatune.app

import kotlinx.coroutines.launch
import android.app.Application
import android.webkit.CookieManager
import com.xatune.app.data.*

class HelperApplication : Application() {
    lateinit var store: LocalStore
        private set
    lateinit var campusRepository: CampusRepository
        private set
    lateinit var repository: TimetableRepository
        private set
    internal lateinit var cookies: SchoolCookies
        private set
    val statistics by lazy { DailyStatistics(this) }
    val updates by lazy { AppUpdateRepository(UpdatePreferences(this)) }
    val peerStore by lazy { PeerTimetableStore(this) }
    val standaloneStore by lazy { StandaloneTimetableStore(this) }
    val xgYjService by lazy { XgYjService(this) }
    val libraryService by lazy { LibraryService(this, cookies, store, SecretVault(this)) }
    val campusNoticeService by lazy { CampusNoticeService(this) }
    val freeClassroomService by lazy { FreeClassroomService(cookies) }
    val scheduleStore by lazy { ScheduleStore(this) }
    val schedulePreferences by lazy { SchedulePreferences(this) }
    val themePreferences by lazy { ThemePreferences(this) }
    val chaoxingStore by lazy { ChaoxingStore(this) }
    val chaoxingCredentialStore: ChaoxingCredentialStorage by lazy { EncryptedChaoxingCredentialStore(this) }
    val chaoxingClient by lazy { ChaoxingClient() }
    val chaoxingController by lazy { ChaoxingController(chaoxingStore, chaoxingCredentialStore, scheduleStore, chaoxingClient) }
    override fun onCreate() {
        super.onCreate()
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val processName = getProcessName()
            if (processName.endsWith(":manual_web")) {
                android.webkit.WebView.setDataDirectorySuffix("manual-campus")
                return
            }
            if (processName.endsWith(":universal_import")) {
                android.webkit.WebView.setDataDirectorySuffix("universal-import")
                return
            }
        }
        if (BuildConfig.DEBUG) android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        val vault = SecretVault(this)
        cookies = SchoolCookies(CookieManager.getInstance().apply { setAcceptCookie(true) }, vault)
        store = LocalStore(this)
        val graduateService = GraduateService(cookies, clearCookiesAction = { cookies.clearGraduateCookies() })
        repository = TimetableRepository(store, vault, cookies, SchoolNetwork(cookies), graduateService)
        campusRepository = CampusRepository(this, store, repository, PayNetwork(cookies))
        com.xatune.app.platform.SystemCoordinator.maintain(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            com.xatune.app.platform.UpdateScheduler.synchronize(this@HelperApplication)
        }
    }
}

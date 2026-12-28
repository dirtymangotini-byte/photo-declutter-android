package com.mangotini.declutter

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.mangotini.declutter.data.AppDatabase
import com.mangotini.declutter.data.SettingsRepository
import com.mangotini.declutter.reminders.ReminderNotifier
import com.mangotini.declutter.reminders.ReminderScheduler
import com.mangotini.declutter.scan.PhotoScanner
import com.mangotini.declutter.update.UpdateCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "photo-declutter.db")
        .fallbackToDestructiveMigration()
        .build()
    val settings = SettingsRepository(context)
    val scanner = PhotoScanner(context, database)
    val reminderScheduler = ReminderScheduler(context)
    val updateCenter = UpdateCenter(context, settings)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

class DeclutterApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderNotifier.ensureChannel(this)
        container.appScope.launch {
            runCatching {
                val settings = container.settings.settings.first()
                if (settings.reminderEnabled) {
                    container.reminderScheduler.ensureScheduled(settings.reminderDay)
                } else {
                    container.reminderScheduler.cancel()
                }
            }
            // Quiet check, at most once a day. Errors are ignored.
            runCatching { container.updateCenter.maybeCheckDaily() }
        }
    }
}

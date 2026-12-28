# Room and Compose ship their own consumer rules.
# Keep the WorkManager worker referenced from the manifest.
-keep class com.mangotini.declutter.reminders.ReminderWorker { *; }

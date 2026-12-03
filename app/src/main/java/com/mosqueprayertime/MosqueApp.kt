package com.mosqueprayertime

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.mosqueprayertime.alarm.AlarmNotifications
import com.mosqueprayertime.data.AppDatabase
import com.mosqueprayertime.data.PrayerRepository
import com.mosqueprayertime.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MosqueApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AlarmNotifications.ensureChannels(this)
    }
}

/** Hand-written dependency container (the app is small enough not to need Hilt). */
class AppContainer(context: Context) {
    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "jamaat.db").build()
    val settings = SettingsRepository(context)
    val prayers = PrayerRepository(db)

    /** Outlives screens and services; used for short writes that must finish (e.g. from receivers). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

val Context.container: AppContainer get() = (applicationContext as MosqueApp).container

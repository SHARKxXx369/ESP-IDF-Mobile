package com.example

import android.app.Application
import android.content.Context
import com.example.data.ProjectRepository
import com.example.data.local.AppDatabase
import com.example.hardware.EspFlasherEngine
import com.example.hardware.UsbSerialManager

class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.getInstance(context)
    val projectRepository: ProjectRepository = ProjectRepository(database.espIdfDao())
    val usbSerialManager: UsbSerialManager = UsbSerialManager(context.applicationContext)
    val flasherEngine: EspFlasherEngine = EspFlasherEngine(usbSerialManager)
    val prefs = context.getSharedPreferences("idf_studio_prefs", Context.MODE_PRIVATE)
}

class IdfStudioApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

package com.deeman.boxes

import android.app.Application
import com.deeman.boxes.di.AppContainer

class BoxesApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.start()
    }
}

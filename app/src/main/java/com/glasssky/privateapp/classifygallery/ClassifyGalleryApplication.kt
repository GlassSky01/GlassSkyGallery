package com.glasssky.privateapp.classifygallery

import android.app.Application
import com.glasssky.privateapp.classifygallery.data.AppContainer

class ClassifyGalleryApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

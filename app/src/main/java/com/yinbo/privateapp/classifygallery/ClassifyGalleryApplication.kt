package com.yinbo.privateapp.classifygallery

import android.app.Application
import com.yinbo.privateapp.classifygallery.data.AppContainer

class ClassifyGalleryApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

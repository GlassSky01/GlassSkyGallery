package com.yinbo.privateapp.classifygallery.data

import android.content.Context
import com.yinbo.privateapp.classifygallery.data.db.AppDatabase
import com.yinbo.privateapp.classifygallery.data.repo.GridPreferenceStore
import com.yinbo.privateapp.classifygallery.data.repo.LibraryRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database by lazy { AppDatabase.create(appContext) }
    private val preferences by lazy { GridPreferenceStore(appContext) }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(
            context = appContext,
            dao = database.libraryDao(),
            preferences = preferences,
        )
    }
}

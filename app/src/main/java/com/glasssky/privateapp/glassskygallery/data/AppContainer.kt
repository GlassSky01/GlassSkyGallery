package com.glasssky.privateapp.glassskygallery.data

import android.content.Context
import com.glasssky.privateapp.glassskygallery.data.db.AppDatabase
import com.glasssky.privateapp.glassskygallery.data.repo.GridPreferenceStore
import com.glasssky.privateapp.glassskygallery.data.repo.LibraryRepository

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

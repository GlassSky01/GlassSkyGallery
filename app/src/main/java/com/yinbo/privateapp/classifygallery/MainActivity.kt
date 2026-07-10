package com.yinbo.privateapp.classifygallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.yinbo.privateapp.classifygallery.ui.GalleryApp
import com.yinbo.privateapp.classifygallery.ui.GalleryViewModel
import com.yinbo.privateapp.classifygallery.ui.GalleryViewModelFactory
import com.yinbo.privateapp.classifygallery.ui.theme.ClassifyGalleryTheme

class MainActivity : ComponentActivity() {
    private val viewModel: GalleryViewModel by viewModels {
        GalleryViewModelFactory((application as ClassifyGalleryApplication).container.libraryRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClassifyGalleryTheme {
                GalleryApp(viewModel = viewModel)
            }
        }
    }
}

package com.glasssky.privateapp.glassskygallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.glasssky.privateapp.glassskygallery.ui.GalleryApp
import com.glasssky.privateapp.glassskygallery.ui.GalleryViewModel
import com.glasssky.privateapp.glassskygallery.ui.GalleryViewModelFactory
import com.glasssky.privateapp.glassskygallery.ui.theme.GlassSkyGalleryTheme

class MainActivity : ComponentActivity() {
    private val viewModel: GalleryViewModel by viewModels {
        GalleryViewModelFactory((application as GlassSkyGalleryApplication).container.libraryRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GlassSkyGalleryTheme {
                GalleryApp(viewModel = viewModel)
            }
        }
    }
}

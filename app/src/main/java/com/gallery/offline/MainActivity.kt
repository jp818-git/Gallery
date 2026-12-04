package com.gallery.offline

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.fragment.app.FragmentActivity
import com.gallery.offline.ui.GalleryApp
import com.gallery.offline.ui.GalleryTheme

// FragmentActivity (a ComponentActivity) is required by BiometricPrompt.
class MainActivity : FragmentActivity() {
    private val vm: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = when (vm.themeMode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            GalleryTheme(dark) { GalleryApp(vm, this) }
        }
    }

    override fun onStart() { super.onStart(); vm.refresh() }
    override fun onStop() { super.onStop(); vm.lock() }
}

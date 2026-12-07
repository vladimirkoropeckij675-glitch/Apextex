package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.ApexStudioScreen
import com.example.ui.theme.ApexTexTheme
import com.example.viewmodel.ApexStudioViewModel

class MainActivity : ComponentActivity() {

  private val studioViewModel: ApexStudioViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )
    setContent {
      val uiState by studioViewModel.uiState.collectAsStateWithLifecycle()
      ApexTexTheme(accentColorArgb = uiState.accentColorArgb) {
        ApexStudioScreen(viewModel = studioViewModel)
      }
    }
  }
}

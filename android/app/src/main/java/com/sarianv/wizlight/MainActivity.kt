package com.sarianv.wizlight

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sarianv.wizlight.ui.MainScreen
import com.sarianv.wizlight.ui.WizTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            WizTheme { MainScreen() }
        }
    }
}

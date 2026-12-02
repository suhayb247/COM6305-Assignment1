package com.eastwest.hospicecare

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.eastwest.hospicecare.ui.navigation.AppNavHost
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

/** The only activity, and the only exported component (SR-13). Screens live in AppNavHost. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as HospiceCareApp).container
        setContent {
            HospiceCareTheme {
                AppNavHost(container)
            }
        }
    }
}

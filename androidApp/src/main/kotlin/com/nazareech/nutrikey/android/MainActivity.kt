package com.nazareech.nutrikey.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.nazareech.nutrikey.android.ui.common.KmpViewModelWrapper
import com.nazareech.nutrikey.android.ui.navigation.NutriKeyAppRoot
import com.nazareech.nutrikey.android.ui.theme.NutriKeyTheme
import com.nazareech.nutrikey.shared.presentation.launch.AppLaunchViewModel
import org.koin.android.ext.android.get

class MainActivity : AppCompatActivity() {

    private val launchHolder: KmpViewModelWrapper<AppLaunchViewModel> by viewModels {
        KmpViewModelWrapper.factory(
            create = { get<AppLaunchViewModel>() },
            onClear = { it.clear() },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            handleDeepLinkIntent(intent)
        }

        setContent {
            NutriKeyTheme {
                NutriKeyAppRoot(appLaunchViewModel = launchHolder.shared)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        launchHolder.shared.onAppForegrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val uriString = intent?.dataString ?: return
        launchHolder.shared.handleDeepLinkUri(uriString)
    }
}

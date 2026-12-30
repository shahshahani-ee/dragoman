package com.virgobit.mytranslator

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.virgobit.mytranslator.talk.Activity
import com.virgobit.mytranslator.ui.AppScreens
import com.virgobit.mytranslator.ui.TranslatorTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as TranslatorApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { TranslatorTheme { AppScreens(app.packs, app.chosen, app.talk) } }
        lifecycleScope.launch {
            // people look at each other, not at the phone
            app.talk.activity.collect { activity ->
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (activity == Activity.LISTENING) window.addFlags(flag) else window.clearFlags(flag)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // never listens unseen
        if (!isChangingConfigurations) app.talk.stop()
    }
}

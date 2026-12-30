package com.virgobit.mytranslator

import android.app.Application
import android.content.ComponentCallbacks2
import com.virgobit.mytranslator.audio.PhoneMic
import com.virgobit.mytranslator.language.Catalog
import com.virgobit.mytranslator.language.ChosenLanguages
import com.virgobit.mytranslator.language.PackStore
import com.virgobit.mytranslator.language.Packs
import com.virgobit.mytranslator.talk.PhoneEngine
import com.virgobit.mytranslator.talk.Talk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

const val TAG = "MyTranslator"

/** Holds what lives as long as the app: the conversation goes on when the phone is turned. */
class TranslatorApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val packs by lazy {
        val catalog = assets.open("languages.json").bufferedReader().use { Catalog.parse(it.readText()) }
        Packs(catalog, PackStore(File(filesDir, "languages"), url = catalog::url), scope)
    }

    val chosen by lazy { ChosenLanguages(packs.catalog, getSharedPreferences("settings", MODE_PRIVATE)) }

    val talk by lazy {
        Talk(scope, PhoneEngine(packs), openMic = ::PhoneMic).also { talk -> scope.launch { chosen.pair.collect(talk::use) } }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // some 400 MB of models, which load again in a moment
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) talk.rest()
    }
}

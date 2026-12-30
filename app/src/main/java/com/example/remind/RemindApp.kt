package com.example.remind

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.example.remind.data.AppDatabase
import com.example.remind.data.AttachmentStore
import com.example.remind.data.Backup
import com.example.remind.data.Repository
import com.example.remind.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RemindApp : Application(), ImageLoaderFactory {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val repository by lazy { Repository(this, AppDatabase.create(this), AttachmentStore(this)) }
    val backup by lazy { Backup(this, repository) }

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(Lang.PREFS, MODE_PRIVATE)
        if (!prefs.contains(Lang.KEY_ENGLISH)) {
            // New installs start in English. Installs from before 1.30 had Hinglish as the
            // default ("seeded" is set on first run), so they keep it. Settings switches either way.
            prefs.edit().putBoolean(Lang.KEY_ENGLISH, !prefs.getBoolean("seeded", false)).apply()
        }
        Lang.english = prefs.getBoolean(Lang.KEY_ENGLISH, true)
        Notifications.createChannel(this)
        appScope.launch {
            repository.seedIfNeeded()
            repository.rescheduleDigests()
            repository.deleteExpired()
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(VideoFrameDecoder.Factory()) }
        .crossfade(true)
        .build()
}

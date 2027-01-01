package com.terir66.bypasskit

import android.app.Application
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import java.io.File

class BypassKitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            val work = File(filesDir, "box").apply { mkdirs() }
            val opt = SetupOptions()
            opt.setBasePath(filesDir.absolutePath)
            opt.setWorkingPath(work.absolutePath)
            opt.setTempPath(cacheDir.absolutePath)
            opt.setFixAndroidStack(false)
            opt.setCommandServerListenPort(0)
            opt.setCommandServerSecret("")
            opt.setLogMaxLines(500)
            opt.setDebug(false)
            opt.setCrashReportSource("")
            opt.setAppVersion("1")
            opt.setAppMarketingVersion("0.4")
            opt.setOomKillerEnabled(false)
            opt.setOomKillerDisabled(true)
            opt.setPowerReportEnabled(false)
            Libbox.setup(opt)
        } catch (e: Throwable) {
            android.util.Log.e("BypassKitApp", "Libbox.setup failed", e)
        }
        AppController.init(this)
    }
}

package com.poco.opthelper.next

import android.app.Application
import com.topjohnwu.superuser.Shell

class DocOptimizerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Shell.enableVerboseLogging = false
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_REDIRECT_STDERR)
                .setTimeout(30L)
        )
    }
}

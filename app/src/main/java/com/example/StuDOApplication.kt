package com.example

import android.app.Application
import com.example.data.AppCaptureSaveCoordinator

class StuDOApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AppCaptureSaveCoordinator.init(this)
    }
}

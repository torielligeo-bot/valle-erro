package it.avopc.valleerro

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Allarmi.creaCanali(this)
    }
}

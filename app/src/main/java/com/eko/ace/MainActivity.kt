package com.eko.ace

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.widget.Button
import android.widget.Toast
import rikka.shizuku.Shizuku

object Mem { var svc: IMemService? = null }

class MainActivity : Activity() {
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) {
            Mem.svc = IMemService.Stub.asInterface(b)
            startService(Intent(applicationContext, OverlayService::class.java))
            moveTaskToBack(true)
        }
        override fun onServiceDisconnected(n: ComponentName) { Mem.svc = null }
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        setContentView(Button(this).apply { text = "Mulai Overlay"; setOnClickListener { begin() } })
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun begin() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (!Shizuku.pingBinder()) return toast("Jalankan Shizuku dulu")
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(1) // setelah diizinkan, tekan tombol lagi
            return
        }
        val args = Shizuku.UserServiceArgs(ComponentName(packageName, MemService::class.java.name))
            .daemon(false).processNameSuffix("mem").version(1)
        Shizuku.bindUserService(args, conn)
    }
}

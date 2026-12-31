package com.eko.ace

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import rikka.shizuku.Shizuku

object Mem {
    var svc: IMemService? = null
    var args: Shizuku.UserServiceArgs? = null
    var conn: ServiceConnection? = null
}

class MainActivity : Activity() {
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) {
            Mem.svc = IMemService.Stub.asInterface(b)
            startService(Intent(applicationContext, OverlayService::class.java))
            moveTaskToBack(true)
            finish()
        }
        override fun onServiceDisconnected(n: ComponentName) { Mem.svc = null }
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val button = Button(this).apply {
            text = "MULAI OVERLAY"
            setTextColor(-1)
            setPadding(80, 40, 80, 40)
            background = GradientDrawable().apply {
                setStroke(5, 0xff4caf50.toInt()); cornerRadius = 24f; setColor(0xff202020.toInt())
            }
            setOnClickListener { begin() }
        }
        setContentView(FrameLayout(this).apply {
            addView(button, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        })
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun begin() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (!Shizuku.pingBinder()) return toast("Jalankan Shizuku dulu")
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(1)
            return
        }
        val args = Shizuku.UserServiceArgs(ComponentName(packageName, MemService::class.java.name))
            .daemon(false).processNameSuffix("mem").version(2)
        Mem.args = args
        Mem.conn = connection
        Shizuku.bindUserService(args, connection)
    }
}

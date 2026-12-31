package com.eko.ace

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.*
import android.widget.*
import java.util.concurrent.Executors

class OverlayService : Service() {
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var regions = listOf<List<String>>()
    private var region = 0
    private var size = 4
    private val cheats = LinkedHashMap<Long, String>() // alamat -> baris pnach

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (root == null) show()
        return START_NOT_STICKY
    }

    private fun button(t: String, onClick: (Button) -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setOnClickListener { onClick(this) }
    }

    private fun show() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START

        val status = TextView(this).apply { setTextColor(-1); text = "Pilih region dulu" }
        val input = EditText(this).apply {
            hint = "Nilai"; setTextColor(-1); setHintTextColor(0xff888888.toInt())
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun task(work: (IMemService) -> Unit) {
            val s = Mem.svc ?: run { status.text = "Shizuku terputus"; return }
            status.text = "Memproses..."
            io.execute {
                try { work(s) } catch (e: Exception) { ui.post { status.text = e.message } }
            }
        }
        fun base() = regions[region][0].toLong(16)

        fun refresh(s: IMemService, count: String) {
            val r = s.results(20)
            ui.post {
                status.text = count
                list.removeAllViews()
                for (k in r.indices step 2) {
                    val off = r[k]
                    val cur = r[k + 1]
                    val item = button("0x%08X = %d".format(off, cur)) {
                        val v = input.text.toString().toLongOrNull()
                        if (v == null) status.text = "Isi nilai baru dulu"
                        else task { m -> m.write(off, v, size); refresh(m, "Tertulis") }
                    }
                    // tekan lama: masukkan alamat ke daftar cheat
                    item.setOnLongClickListener {
                        val v = input.text.toString().toLongOrNull() ?: cur
                        val type = when (size) { 1 -> 0; 2 -> 1; else -> 2 }
                        val masked = v and ((1L shl (8 * size)) - 1)
                        cheats[off] = "patch=1,EE,%d%07X,extended,%08X".format(type, off, masked)
                        status.text = "Masuk daftar (${cheats.size}): ${cheats[off]}"
                        true
                    }
                    list.addView(item)
                }
            }
        }

        fun scan(mode: Int) {
            val v = input.text.toString().toLongOrNull()
            if (regions.isEmpty()) { status.text = "Pilih region dulu"; return }
            if (v == null && (mode == 0 || mode == 2)) { status.text = "Isi nilai"; return }
            val b = base(); val w = size
            task { s -> val n = s.scan(b, w, v ?: 0, mode); refresh(s, "$n hasil") }
        }

        fun row(vararg v: View) = LinearLayout(this).apply {
            v.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(status)
            addView(row(button("Region") { b ->
                if (regions.isNotEmpty()) region = (region + 1) % regions.size
                task { s ->
                    val r = if (regions.isEmpty()) s.regions().lines().filter { it.isNotEmpty() }.map { it.split("|") } else regions
                    ui.post {
                        regions = r
                        if (r.isEmpty()) status.text = "Region tidak ditemukan" else {
                            val x = r[region]
                            b.text = "Region ${region + 1}/${r.size}"
                            status.text = "${x[0]} (${x[1]} MB) ${x[2]}"
                        }
                    }
                }
            }, button("4 byte") { b -> size = if (size == 4) 1 else size * 2; b.text = "$size byte" }))
            addView(input)
            addView(row(button("Scan awal") { scan(0) }, button("Tak tahu") { scan(1) }, button("Cari =") { scan(2) }))
            addView(row(button("Naik") { scan(3) }, button("Turun") { scan(4) },
                button("Beda") { scan(5) }, button("Tetap") { scan(6) }))
            addView(button("Refresh nilai") { task { s -> refresh(s, "Diperbarui") } })
            addView(row(button("Salin PNACH") {
                if (cheats.isEmpty()) status.text = "Tekan lama sebuah hasil dulu" else {
                    val text = "gametitle=Cheat buatan sendiri\n\n" + cheats.values.joinToString("\n") + "\n"
                    (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("pnach", text))
                    status.text = text
                }
            }, button("Hapus daftar") { cheats.clear(); status.text = "Daftar kosong" }))
            addView(ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(-1, 300))
        }
        val panel = body.apply { visibility = View.GONE; setBackgroundColor(0xee202020.toInt()) }

        val toggle = button("CE") {
            val open = panel.visibility == View.GONE
            panel.visibility = if (open) View.VISIBLE else View.GONE
            // fokus hanya saat panel terbuka agar keyboard bisa muncul
            lp.flags = if (open) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                       else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            lp.width = if (open) (320 * resources.displayMetrics.density).toInt() else -2
            wm.updateViewLayout(root, lp)
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(toggle, LinearLayout.LayoutParams(-2, -2))
            addView(ScrollView(context).apply { addView(panel) })
        }
        wm.addView(root, lp)
    }

    override fun onDestroy() {
        root?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        root = null
        io.shutdown()
    }
}

package com.eko.ace

import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.*
import android.widget.*
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class OverlayService : Service() {
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private val watchTimer = Handler(Looper.getMainLooper())
    private var regions = listOf<List<String>>()
    private var region = 0
    private var size = 4
    private var scanSize = 4

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (root == null) show()
        return START_NOT_STICKY
    }

    private fun button(t: String, onClick: (Button) -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setOnClickListener { onClick(this) }
    }

    private fun field(h: String, type: Int) = EditText(this).apply {
        hint = h; setTextColor(-1); setHintTextColor(0xff888888.toInt()); inputType = type
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        v.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun copy(text: String) = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText("pnach", text))

    /** Nilai desimal -> baris PNACH (hex). null jika tidak muat di ukuran byte. */
    private fun pnach(off: Long, value: Long?, bytes: Int): String? {
        if (value == null) return null
        val bits = 8 * bytes
        if (value < -(1L shl (bits - 1)) || value >= (1L shl bits)) return null
        val type = when (bytes) { 1 -> 0; 2 -> 1; else -> 2 }
        return "patch=1,EE,%d%07X,extended,%08X".format(type, off, value and ((1L shl bits) - 1))
    }

    private fun show() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START

        val number = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        val status = TextView(this).apply { setTextColor(-1); text = "Pilih region dulu" }
        val input = field("Nilai, pisahkan koma: 100,255", InputType.TYPE_CLASS_PHONE)
        val list = column()
        val editor = column()
        val code = field("Isi file PNACH", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply { textSize = 12f }
        val scroll = ScrollView(this)

        fun task(work: (IMemService) -> Unit) {
            val s = Mem.svc ?: run { status.text = "Shizuku terputus"; return }
            status.text = "Memproses..."
            io.execute {
                try { work(s) } catch (e: Exception) { ui.post { status.text = e.message } }
            }
        }

        fun edit(off: Long, current: Long) {
            val bytes = scanSize
            val name = field("Nama cheat (misal EXP)", InputType.TYPE_CLASS_TEXT)
            val value = field("Value", number or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply { setText(current.toString()) }
            val preview = TextView(this).apply { setTextColor(0xff80ff80.toInt()) }
            var isFloat = false
            fun raw(): Long? = if (isFloat)
                value.text.toString().toFloatOrNull()?.toRawBits()?.toLong()?.and(0xffffffffL)
                else value.text.toString().toLongOrNull()
            fun line() = pnach(off, raw(), bytes)
            fun update() { preview.text = line() ?: "Nilai kosong atau terlalu besar" }
            value.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = update()
            })
            update()
            editor.removeAllViews()
            editor.addView(TextView(this).apply { setTextColor(-1); text = "Edit 0x%08X (%d byte)".format(off, bytes) })
            editor.addView(name)
            editor.addView(value)
            if (bytes == 4) editor.addView(button("Mode: Int") { b ->
                val bits = raw()
                isFloat = !isFloat
                b.text = if (isFloat) "Mode: Float" else "Mode: Int"
                value.setText(if (bits == null) "" else if (isFloat) Float.fromBits(bits.toInt()).toString() else bits.toString())
            })
            editor.addView(preview)
            editor.addView(row(button("Tulis") {
                val v = raw()
                if (v != null && line() != null) task { s ->
                    s.write(off, v, bytes); ui.post { status.text = "Tertulis ke game" }
                }
            }, button("+ PNACH") {
                line()?.let {
                    if (code.text.isEmpty()) code.setText("gametitle=Cheat buatan sendiri\n")
                    code.append("\n// ${name.text}\n$it\n")
                    status.text = "Ditambahkan ke PNACH"
                }
            }, button("Salin baris") { line()?.let { copy(it); status.text = "Baris disalin" } },
                button("X") { editor.removeAllViews() }))
            scroll.scrollTo(0, 0)
        }

        fun showResults(r: LongArray, message: String) {
            status.text = message
            list.removeAllViews()
            for (k in r.indices step 2) {
                val f = Float.fromBits(r[k + 1].toInt())
                val hint = if (scanSize == 4 && Math.abs(f) >= 0.01f && Math.abs(f) <= 1e7f) "  (float $f)" else ""
                list.addView(button("0x%08X = %d".format(r[k], r[k + 1]) + hint) { edit(r[k], r[k + 1]) })
            }
        }

        val times = field("Kali", InputType.TYPE_CLASS_NUMBER).apply { setText("5") }
        var autoMode = 0 // 0 mati, 9 turun, 10 naik
        var samples = 0

        fun tick(base: Long, w: Int) {
            val s = Mem.svc ?: return
            if (autoMode == 0 || io.isShutdown) return
            io.execute {
                try {
                    s.scan(base, w, 0, 8)
                    ui.post {
                        if (autoMode != 0) status.text = "Merekam... ${++samples} sampel"
                        ui.postDelayed({ tick(base, w) }, 700)
                    }
                } catch (e: Exception) { ui.post { status.text = e.message } }
            }
        }

        fun auto(mode: Int, label: String, b: Button) {
            if (regions.isEmpty()) { status.text = "Pilih region dulu"; return }
            if (autoMode != 0 && autoMode != mode) { status.text = "Matikan auto yang lain dulu"; return }
            val base = regions[region][0].toLong(16)
            if (autoMode == 0) {
                val w = size
                autoMode = mode
                samples = 0
                b.text = "$label: ON"
                task { s ->
                    s.scan(base, w, 0, 7)
                    ui.post { scanSize = w; list.removeAllViews(); tick(base, w) }
                }
            } else {
                val n = times.text.toString().toLongOrNull() ?: 5
                val w = scanSize
                autoMode = 0
                ui.removeCallbacksAndMessages(null)
                b.text = "$label: OFF"
                task { s ->
                    val count = s.scan(base, w, n, mode)
                    val r = s.results(20)
                    ui.post { showResults(r, "$count hasil berubah $n kali") }
                }
            }
        }

        fun scan(mode: Int) {
            if (autoMode != 0) { status.text = "Matikan auto dulu"; return }
            val parts = input.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val values = parts.mapNotNull { it.toLongOrNull() }.toLongArray()
            if (values.size != parts.size) { status.text = "Nilai tidak valid"; return }
            if (regions.isEmpty()) { status.text = "Pilih region dulu"; return }
            if (values.isEmpty() && (mode == 0 || mode == 2)) { status.text = "Isi nilai"; return }
            val base = regions[region][0].toLong(16)
            val w = size
            task { s ->
                s.setValues(values)
                val n = s.scan(base, w, 0, mode)
                val r = s.results(20)
                ui.post {
                    scanSize = w
                    editor.removeAllViews()
                    showResults(r, "$n hasil")
                }
            }
        }

        val address = field("Kode, misal 20C08928,20C08930", InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)

        val watch = LinkedHashMap<Long, Int>() // alamat -> ukuran byte
        val highest = HashMap<Long, Long>()
        val watchList = column()
        val rows = HashMap<Long, Button>()
        val current = HashMap<Long, Long>()
        var round = 0

        fun describe(v: Long, bytes: Int): String {
            if (bytes != 4) return "$v"
            val f = Float.fromBits(v.toInt())
            return if (v != 0L && Math.abs(f) >= 0.001f && Math.abs(f) <= 1e7f) "$v | float $f" else "$v"
        }

        fun poll(mine: Int, base: Long) {
            val s = Mem.svc ?: return
            if (mine != round || watch.isEmpty() || io.isShutdown) return
            val offs = watch.keys.toLongArray()
            io.execute {
                try {
                    val r = s.peek(base, offs)
                    ui.post {
                        if (mine != round) return@post
                        offs.forEachIndexed { k, off ->
                            val bytes = watch[off] ?: return@forEachIndexed
                            val v = r[k] and ((1L shl (8 * bytes)) - 1)
                            current[off] = v
                            // float positif juga berurutan, jadi maks bisa dibandingkan langsung
                            val top = maxOf(v, highest[off] ?: v)
                            highest[off] = top
                            rows[off]?.text = "0x%08X = %s\nmaks %s".format(off, describe(v, bytes), describe(top, bytes))
                        }
                        // Handler tersendiri agar tidak terhapus saat Auto dimatikan
                        watchTimer.postDelayed({ poll(mine, base) }, 1000)
                    }
                } catch (e: Exception) { ui.post { status.text = e.message } }
            }
        }

        // terima beberapa kode dipisah koma: 20C08928,20C08930
        fun check() {
            if (regions.isEmpty()) { status.text = "Pilih region dulu"; return }
            for (part in address.text.toString().split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }) {
                val raw = part.removePrefix("0x")
                val hex = raw.toLongOrNull(16) ?: run { status.text = "Kode tidak valid: $part"; return }
                val isCode = raw.length == 8 && raw[0] in "012"
                val bytes = if (!isCode) 4 else when (raw[0]) { '0' -> 1; '1' -> 2; else -> 4 }
                val off = if (isCode) hex and 0x0FFFFFFF else hex
                if (off < 0 || off > RAM - 4) { status.text = "Di luar RAM PS2: $part"; return }
                watch[off] = bytes
                if (rows[off] == null) {
                    val item = button("0x%08X".format(off)) {
                        current[off]?.let { v -> scanSize = watch[off] ?: 4; edit(off, v) }
                    }
                    rows[off] = item
                    watchList.addView(item)
                }
            }
            watchTimer.removeCallbacksAndMessages(null)
            poll(++round, regions[region][0].toLong(16))
        }

        fun clearWatch() {
            round++
            watchTimer.removeCallbacksAndMessages(null)
            watch.clear(); rows.clear(); highest.clear(); current.clear()
            watchList.removeAllViews()
        }

        fun close() {
            val args = Mem.args
            val conn = Mem.conn
            if (args != null && conn != null) runCatching { Shizuku.unbindUserService(args, conn, true) }
            Mem.svc = null
            stopSelf()
        }

        val panel = column().apply {
            visibility = View.GONE
            setBackgroundColor(0xee202020.toInt())
            addView(status)
            addView(editor)
            addView(row(button("Region") { b ->
                if (regions.isNotEmpty()) region = (region + 1) % regions.size
                task { s ->
                    val r = regions.ifEmpty { s.regions().lines().filter { it.isNotEmpty() }.map { it.split("|") } }
                    ui.post {
                        regions = r
                        if (r.isEmpty()) status.text = "Region tidak ditemukan" else {
                            b.text = "Region ${region + 1}/${r.size}"
                            status.text = "${r[region][0]} (${r[region][1]} MB) ${r[region][2]}"
                        }
                    }
                }
            }, button("4 byte") { b -> size = if (size == 4) 1 else size * 2; b.text = "$size byte" }))
            addView(address)
            addView(row(button("Cek alamat") { check() }, button("Hapus pantauan") { clearWatch() }))
            addView(watchList)
            addView(input)
            addView(row(button("Scan awal") { scan(0) }, button("Tak tahu") { scan(1) }, button("Cari =") { scan(2) }))
            addView(row(button("Naik") { scan(3) }, button("Turun") { scan(4) },
                button("Beda") { scan(5) }, button("Tetap") { scan(6) }))
            addView(row(button("Auto Turun: OFF") { auto(9, "Auto Turun", it) },
                button("Auto Naik: OFF") { auto(10, "Auto Naik", it) }, times))
            addView(button("Refresh nilai") {
                task { s -> val r = s.results(20); ui.post { showResults(r, "Diperbarui") } }
            })
            addView(list)
            addView(code)
            addView(row(button("Salin PNACH") {
                copy(code.text.toString()); status.text = "PNACH disalin"
            }, button("Hapus PNACH") { code.setText("") }))
            addView(button("Tutup aplikasi") { close() })
        }

        val toggle = button("CE") {
            val open = panel.visibility == View.GONE
            panel.visibility = if (open) View.VISIBLE else View.GONE
            lp.flags = if (open) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                       else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            lp.width = if (open) (320 * resources.displayMetrics.density).toInt() else -2
            wm.updateViewLayout(root, lp)
        }
        scroll.addView(panel)
        root = column().apply {
            addView(toggle, LinearLayout.LayoutParams(-2, -2))
            addView(scroll)
        }
        wm.addView(root, lp)
    }

    override fun onDestroy() {
        root?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        root = null
        watchTimer.removeCallbacksAndMessages(null)
        io.shutdown()
    }
}

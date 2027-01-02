package com.eko.ace

import java.util.BitSet
import kotlin.system.exitProcess

const val TARGET = "xyz.aethersx2.android"
const val RAM = 0x2000000 // RAM utama PS2: 32 MB

/** Berjalan di proses Shizuku (uid shell/root). Akses memori lewat run-as. */
class MemService : IMemService.Stub() {
    private var base = 0L
    private var width = 4
    private var prev = ByteArray(0)
    private var found = BitSet()
    private var wanted = LongArray(0)

    /** Baca 4 byte di tiap alamat tanpa mengambil seluruh RAM. */
    override fun peek(base: Long, offsets: LongArray): LongArray {
        if (base != this.base) prev = ByteArray(0)
        this.base = base
        val id = pid()
        return LongArray(offsets.size) { k ->
            val d = exec("run-as", pkg, "dd", "if=/proc/$id/mem", "bs=1", "skip=${base + offsets[k]}", "count=4")
            check(d.size == 4) { "Gagal baca alamat" }
            (0 until 4).fold(0L) { v, i -> v or ((d[i].toLong() and 0xff) shl (8 * i)) }
        }
    }

    override fun setValues(values: LongArray) { wanted = values }
    private var ups = IntArray(0)
    private var downs = IntArray(0)

    // mode 7: mulai rekam, 8: ambil sampel, 9: simpan yang turun N kali, 10: naik N kali
    private fun auto(base: Long, size: Int, times: Long, mode: Int): Int {
        if (mode == 7) {
            if (prev.isEmpty() || base != this.base || size != width) scan(base, size, 0, 1)
            else prev = snapshot()
            ups = IntArray(RAM / width)
            downs = IntArray(RAM / width)
            return found.cardinality()
        }
        check(ups.isNotEmpty()) { "Auto belum dimulai" }
        val now = if (mode == 8) snapshot() else prev
        var i = found.nextSetBit(0)
        while (i >= 0) {
            if (mode == 8) {
                val n = get(now, i * width)
                val o = get(prev, i * width)
                if (n > o) ups[i]++ else if (n < o) downs[i]++
            } else {
                val hit = if (mode == 9) downs[i].toLong() == times && ups[i] == 0
                          else ups[i].toLong() == times && downs[i] == 0
                if (!hit) found.clear(i)
            }
            i = found.nextSetBit(i + 1)
        }
        prev = now
        return found.cardinality()
    }

    private fun exec(vararg cmd: String): ByteArray {
        val p = ProcessBuilder(*cmd).start()
        val out = p.inputStream.readBytes()
        val err = p.errorStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "${cmd.first()}: ${err.take(200)}" }
        return out
    }

    private var pkg = TARGET

    /** Cari proses emulator yang sedang berjalan, apa pun nama paketnya. */
    private fun pid(): String {
        val hit = String(exec("ps", "-A", "-o", "PID,NAME")).lineSequence()
            .map { it.trim().split(Regex("\\s+")) }
            .firstOrNull { it.size == 2 && ':' !in it[1] &&
                (it[1] == TARGET || Regex("sx2|aether", RegexOption.IGNORE_CASE).containsMatchIn(it[1])) }
        checkNotNull(hit) { "Proses emulator tidak ditemukan" }
        pkg = hit[1]
        return hit[0]
    }

    override fun regions(): String =
        pid().let { id -> String(exec("run-as", pkg, "cat", "/proc/$id/maps")) }.lineSequence().mapNotNull { line ->
            val f = line.split(Regex("\\s+"), 6)
            if (f.size < 5 || !f[1].startsWith("rw")) return@mapNotNull null
            val (a, b) = f[0].split("-").map { it.toLong(16) }
            if (b - a < RAM) null else "${a.toString(16)}|${(b - a) shr 20}|${f.getOrElse(5) { "anon" }}"
        }.sortedByDescending { "memfd" in it || "ashmem" in it }.joinToString("\n")

    private fun snapshot(): ByteArray {
        val id = pid()
        val data = exec("run-as", pkg, "dd", "if=/proc/$id/mem", "bs=4096",
            "skip=${base / 4096}", "count=${RAM / 4096}")
        check(data.size == RAM) { "Gagal baca region (${data.size} byte)" }
        return data
    }

    private fun get(d: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until width) v = v or ((d[off + i].toLong() and 0xff) shl (8 * i))
        return v
    }

    // mode: 0 awal=nilai, 1 awal tak diketahui, 2 =nilai, 3 naik, 4 turun, 5 berubah, 6 tetap
    override fun scan(base: Long, size: Int, value: Long, mode: Int): Int {
        if (mode == 11) { // baca satu alamat, value = offset
            if (base != this.base) prev = ByteArray(0)
            this.base = base
            val d = snapshot()
            var v = 0L
            for (i in 0 until size) v = v or ((d[value.toInt() + i].toLong() and 0xff) shl (8 * i))
            return v.toInt()
        }
        if (mode >= 7) return auto(base, size, value, mode)
        if (mode > 1) check(prev.isNotEmpty() && base == this.base && size == width) { "Lakukan scan awal dulu" }
        this.base = base
        width = size
        val now = snapshot()
        val mask = (1L shl (8 * size)) - 1
        val set = wanted.map { it and mask }.toHashSet()
        if (mode <= 1) {
            found = BitSet(RAM / size)
            for (i in 0 until RAM / size) if (mode == 1 || get(now, i * size) in set) found.set(i)
        } else {
            var i = found.nextSetBit(0)
            while (i >= 0) {
                val n = get(now, i * size)
                val o = get(prev, i * size)
                val keep = when (mode) { 2 -> n in set; 3 -> n > o; 4 -> n < o; 5 -> n != o; else -> n == o }
                if (!keep) found.clear(i)
                i = found.nextSetBit(i + 1)
            }
        }
        prev = now
        return found.cardinality()
    }

    /** Pasangan [offset, nilai terkini]. */
    override fun results(max: Int): LongArray {
        if (prev.isEmpty()) return LongArray(0)
        val now = snapshot()
        val out = ArrayList<Long>()
        var i = found.nextSetBit(0)
        while (i >= 0 && out.size < max * 2) {
            out.add((i * width).toLong()); out.add(get(now, i * width))
            i = found.nextSetBit(i + 1)
        }
        return out.toLongArray()
    }

    override fun write(offset: Long, value: Long, size: Int) {
        val id = pid()
        val p = ProcessBuilder("run-as", pkg, "dd", "of=/proc/$id/mem", "bs=1",
            "seek=${base + offset}", "count=$size", "conv=notrunc").start()
        p.outputStream.use { s -> s.write(ByteArray(size) { (value shr (8 * it)).toByte() }) }
        check(p.waitFor() == 0) { "Gagal menulis" }
    }

    override fun destroy() { exitProcess(0) }
}

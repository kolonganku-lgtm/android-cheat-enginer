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

    private fun exec(vararg cmd: String): ByteArray {
        val p = ProcessBuilder(*cmd).start()
        val out = p.inputStream.readBytes()
        val err = p.errorStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "${cmd.first()}: ${err.take(200)}" }
        return out
    }

    private fun pid(): String {
        val p = ProcessBuilder("pidof", TARGET).start()
        val s = p.inputStream.bufferedReader().readText().trim()
        check(s.isNotEmpty()) { "AetherSX2 belum berjalan" }
        return s.split(" ")[0]
    }

    override fun regions(): String =
        String(exec("run-as", TARGET, "cat", "/proc/${pid()}/maps")).lineSequence().mapNotNull { line ->
            val f = line.split(Regex("\\s+"), 6)
            if (f.size < 5 || !f[1].startsWith("rw")) return@mapNotNull null
            val (a, b) = f[0].split("-").map { it.toLong(16) }
            if (b - a < RAM) null else "${a.toString(16)}|${(b - a) shr 20}|${f.getOrElse(5) { "anon" }}"
        }.sortedByDescending { "memfd" in it || "ashmem" in it }.joinToString("\n")

    private fun snapshot(): ByteArray {
        val data = exec("run-as", TARGET, "dd", "if=/proc/${pid()}/mem", "bs=4096",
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
        if (mode > 1) check(prev.isNotEmpty() && base == this.base && size == width) { "Lakukan scan awal dulu" }
        this.base = base
        width = size
        val now = snapshot()
        val v = value and ((1L shl (8 * size)) - 1)
        if (mode <= 1) {
            found = BitSet(RAM / size)
            for (i in 0 until RAM / size) if (mode == 1 || get(now, i * size) == v) found.set(i)
        } else {
            var i = found.nextSetBit(0)
            while (i >= 0) {
                val n = get(now, i * size)
                val o = get(prev, i * size)
                val keep = when (mode) { 2 -> n == v; 3 -> n > o; 4 -> n < o; 5 -> n != o; else -> n == o }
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
        val p = ProcessBuilder("run-as", TARGET, "dd", "of=/proc/${pid()}/mem", "bs=1",
            "seek=${base + offset}", "count=$size", "conv=notrunc").start()
        p.outputStream.use { s -> s.write(ByteArray(size) { (value shr (8 * it)).toByte() }) }
        check(p.waitFor() == 0) { "Gagal menulis" }
    }

    override fun destroy() { exitProcess(0) }
}

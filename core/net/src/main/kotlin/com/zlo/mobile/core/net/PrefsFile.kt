package com.zlo.mobile.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The few hundred bytes the app keeps: paired computers, sealed tokens, a draft, switches.
 *
 * The file is the one AndroidX DataStore wrote up to 0.8 (`files/datastore/<name>.preferences_pb`) and in
 * its format, so an update keeps everything and going back does too. It is a protobuf
 * `map<string, Value>`, where a value here is a boolean (1) or a string (5); any other is carried along as it was.
 *
 * It is read once, on construction: the first frame has to know which screen it is.
 */
class PrefsFile(private val file: File) {
    private val turn = Mutex()

    @Volatile private var held: Map<String, Any> = read()

    fun string(key: String): String? = held[key] as? String
    fun boolean(key: String): Boolean? = held[key] as? Boolean

    /** Null takes a key away. What is on disk is whole at any moment, and is there when this returns. */
    suspend fun edit(change: (MutableMap<String, Any?>) -> Unit) = turn.withLock {
        val next = HashMap<String, Any?>(held).also(change)
        val clean = HashMap<String, Any>(next.size)
        for ((k, v) in next) if (v != null) clean[k] = v
        withContext(Dispatchers.IO) { write(clean) }
        held = clean
    }

    private class Raw(val bytes: ByteArray)

    private fun read(): Map<String, Any> {
        val bytes = try {
            if (!file.exists()) return emptyMap()
            file.readBytes()
        } catch (_: IOException) {
            return emptyMap()
        }
        return runCatching { decode(bytes) }.getOrDefault(emptyMap())
    }

    private fun write(all: Map<String, Any>) {
        file.parentFile?.mkdirs()
        val fresh = File(file.path + ".tmp")
        FileOutputStream(fresh).use {
            it.write(encode(all))
            it.fd.sync()
        }
        if (!fresh.renameTo(file)) throw IOException("could not replace ${file.name}")
    }

    internal companion object {
        private class In(val b: ByteArray, var at: Int = 0, val end: Int = b.size) {
            fun varint(): Int {
                var out = 0L
                var shift = 0
                while (true) {
                    val x = b[at++].toInt()
                    out = out or ((x and 0x7f).toLong() shl shift)
                    if (x >= 0) return out.toInt()
                    shift += 7
                }
            }

            fun block(): In = varint().let { n -> In(b, at, at + n).also { at += n } }
            fun rest(): ByteArray = b.copyOfRange(at, end)
        }

        private fun decode(bytes: ByteArray): Map<String, Any> {
            val out = HashMap<String, Any>()
            val all = In(bytes)
            while (all.at < all.end) {
                require(all.varint() == 0x0a) { "not a preferences file" }
                val entry = all.block()
                var key = ""
                var value: Any? = null
                while (entry.at < entry.end) {
                    val tag = entry.varint()
                    val part = entry.block()
                    if (tag == 0x0a) key = String(part.rest(), Charsets.UTF_8)
                    else if (tag == 0x12) {
                        val whole = part.rest()
                        value = when (part.varint()) {
                            0x08 -> part.varint() != 0
                            0x2a -> String(part.block().rest(), Charsets.UTF_8)
                            else -> Raw(whole)
                        }
                    }
                }
                if (value != null) out[key] = value
            }
            return out
        }

        private fun ByteArrayOutputStream.varint(n: Int) {
            var v = n
            while (v and 0x7f.inv() != 0) {
                write(v and 0x7f or 0x80)
                v = v ushr 7
            }
            write(v)
        }

        private fun ByteArrayOutputStream.block(tag: Int, bytes: ByteArray) {
            write(tag)
            varint(bytes.size)
            write(bytes)
        }

        private fun encode(all: Map<String, Any>): ByteArray {
            val out = ByteArrayOutputStream()
            for ((key, value) in all) {
                val v = ByteArrayOutputStream()
                when (value) {
                    is Boolean -> v.run { write(0x08); write(if (value) 1 else 0) }
                    is Raw -> v.write(value.bytes)
                    else -> v.block(0x2a, value.toString().toByteArray())
                }
                val entry = ByteArrayOutputStream()
                entry.block(0x0a, key.toByteArray())
                entry.block(0x12, v.toByteArray())
                out.block(0x0a, entry.toByteArray())
            }
            return out.toByteArray()
        }
    }
}

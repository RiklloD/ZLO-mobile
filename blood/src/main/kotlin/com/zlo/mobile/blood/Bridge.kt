package com.zlo.mobile.blood

/** The way to and from the Blood side; `bridge.c` finds these by name. */
object Bridge {
    @Volatile var screen: Screen? = null

    /** An order, on the view's render thread: it must only be handed on. */
    @JvmStatic fun call(op: Int, id: Long, a: ByteArray, b: ByteArray) {
        screen?.call(op, id, String(a, Charsets.UTF_8), String(b, Charsets.UTF_8))
    }

    /** One request of a job, on its worker thread, which waits for it. [meta] is filled as `carrier.blood` says. */
    @JvmStatic fun ask(env: ByteArray, method: ByteArray, path: ByteArray, kind: ByteArray, body: ByteArray, have: ByteArray, timeout: Long, meta: ByteArray): ByteArray? =
        Engine.instance?.ask(String(env), String(method), String(path), String(kind), body, String(have), timeout, meta)

    /** Does a job in Blood: takes its box, answers the box of what came of it. */
    @JvmStatic external fun work(job: Long): Long

    /** Where the garden's compiled shader is kept, so that the next start has it at once. */
    @JvmStatic external fun keep(path: String)
}

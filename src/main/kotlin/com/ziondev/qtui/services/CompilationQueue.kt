package com.ziondev.qtui.services

import java.util.concurrent.ExecutorService

/** Serializes writers and discards superseded work before it can publish output. */
internal class CompilationQueue(private val executor: ExecutorService) : AutoCloseable {
    private val lock = Any()
    private val latest = mutableMapOf<String, Ticket>()
    private var closed = false

    inner class Ticket internal constructor(private val key: String) {
        fun isCurrent(): Boolean = synchronized(lock) { !closed && latest[key] === this }

        fun publish(action: () -> Unit): Boolean = synchronized(lock) {
            if (closed || latest[key] !== this) return@synchronized false
            action()
            true
        }
    }

    fun submit(key: String, action: (Ticket) -> Unit) = synchronized(lock) {
        if (closed) return@synchronized
        val ticket = Ticket(key)
        latest[key] = ticket
        executor.execute {
            try {
                if (ticket.isCurrent()) action(ticket)
            } finally {
                synchronized(lock) {
                    if (latest[key] === ticket) latest.remove(key)
                }
            }
        }
    }

    override fun close() = synchronized(lock) {
        closed = true
        latest.clear()
        executor.shutdownNow()
        Unit
    }
}

package com.personalization.ui.popups

import android.os.Handler
import android.os.Looper

/** Состояние отправок формы одного показа, на главном потоке. */
internal class PopupV3FormEvents {
    private val handler = Handler(Looper.getMainLooper())
    private val pending = mutableSetOf<Any>()
    private val waiters = mutableListOf<Runnable>()
    var submitted = false
        private set

    fun send(event: (() -> Unit) -> Unit) {
        submitted = true
        val token = Any()
        pending.add(token)
        event {
            pending.remove(token)
            if (pending.isEmpty()) waiters.toList().forEach { it.run() }
        }
    }

    fun await(spin: () -> Unit) {
        if (pending.isEmpty()) { spin(); return }
        val waiter = object : Runnable {
            override fun run() {
                if (!waiters.remove(this)) return
                handler.removeCallbacks(this)
                spin()
            }
        }
        waiters.add(waiter)
        handler.postDelayed(waiter, 3000L)
    }
}

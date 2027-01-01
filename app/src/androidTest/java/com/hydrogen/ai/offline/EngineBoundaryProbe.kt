package com.hydrogen.ai.offline

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import com.orbit.engine.EngineWire
import com.orbit.engine.LocalEngineService
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Reach the production binding and take the sender UID from Binder, not from an app assertion. */
internal class EngineBoundaryProbe(private val context: Context) : AutoCloseable {
    private val binders = LinkedBlockingQueue<IBinder>()
    private val replies = LinkedBlockingQueue<Message>()
    private val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
        replies.offer(Message.obtain(message)); true
    })
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder) { binders.offer(binder) }
        override fun onServiceDisconnected(name: ComponentName?) {}
    }
    private val bound = context.bindService(Intent(context, LocalEngineService::class.java), connection, Context.BIND_AUTO_CREATE)
    private fun messenger(): Messenger {
        check(bound)
        return Messenger(checkNotNull(binders.poll(10, TimeUnit.SECONDS)) { "Engine did not bind" })
    }
    private val remote by lazy { messenger() }

    /** What picks each word of a reply. */
    var samplers = ""
        private set
    /** How many tokens of the last prompt the engine had already read. */
    var reused = 0
        private set

    fun verifyIsolation(): Int {
        val root = File(context.applicationInfo.dataDir)
        val files = listOf(File(root, "shared_prefs/orbit-engine-boundary.fixture"), File(root, "files/hydrogen_chats/.engine-boundary.fixture"))
        val created = mutableListOf<File>()
        try {
            for (file in files) {
                file.parentFile!!.mkdirs()
                check(file.createNewFile())
                created.add(file)
                file.writeText("synthetic-marker")
                check(file.readText() == "synthetic-marker")
            }
            remote.send(Message.obtain(null, 16901, 1, 0).also { it.replyTo = reply })
            val result = checkNotNull(replies.poll(10, TimeUnit.SECONDS)) { "No isolated engine receipt" }
            try {
                check(result.what == EngineWire.OK && result.arg1 == 1)
                check(result.sendingUid >= 0 && result.sendingUid != Process.myUid() && result.data.getInt("uid", -1) == result.sendingUid)
                check(result.data.getBoolean("privatePreferences", true) == false && result.data.getBoolean("privateChat", true) == false)
                samplers = result.data.getString("samplers").orEmpty()
                reused = result.data.getInt("reused", -1)
                check(files.all { it.readText() == "synthetic-marker" })
                return result.data.getInt("pid", -1).also { check(it > 0 && it != Process.myPid()) }
            } finally { result.recycle() }
        } finally { for (file in created) check(file.delete()) }
    }

    fun stopExactProcess(pid: Int) {
        check(pid > 0 && pid != Process.myPid() && remote.binder.isBinderAlive)
        remote.send(Message.obtain(null, 16902, 2, pid).also { it.replyTo = reply })
        val deadline = android.os.SystemClock.elapsedRealtime() + 10000
        while (remote.binder.isBinderAlive && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(20)
        check(!remote.binder.isBinderAlive) { "The exact child binding remained alive" }
    }
    override fun close() { if (bound) context.unbindService(connection) }
}

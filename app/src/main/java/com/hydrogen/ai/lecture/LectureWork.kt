package com.hydrogen.ai.lecture

import kotlinx.coroutines.Job
import java.io.File

/** A profile wipe cancels active downloads and inference, as well as invalidating disk writers. */
internal object LectureWork {
    private val jobs = mutableMapOf<String, MutableSet<Job>>()
    fun track(filesDir: File, job: Job) {
        val key = filesDir.absolutePath
        synchronized(jobs) { jobs.getOrPut(key) { mutableSetOf() }.add(job) }
        job.invokeOnCompletion {
            synchronized(jobs) {
                jobs[key]?.remove(job)
                if (jobs[key].isNullOrEmpty()) jobs.remove(key)
            }
        }
    }
    fun cancelFor(filesDir: File) {
        val cancelled = synchronized(jobs) { jobs.remove(filesDir.absolutePath).orEmpty().toList() }
        cancelled.forEach { it.cancel() }
    }
}

package com.hydrogen.ai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.ExternalResource

/**
 * Gives a test class its main dispatcher and clears the view models a test made, as Android does when a screen closes.
 * Without that, their work goes on into the tests after it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : ExternalResource() {
    private val store = ViewModelStore()
    private val kept = mutableListOf<ViewModel>()

    fun <T : ViewModel> keep(viewModel: T): T = viewModel.also { store.put("test-${kept.size}", it); kept += it }

    override fun before() = Dispatchers.setMain(dispatcher)

    override fun after() {
        store.clear()
        finishWork(kept, dispatcher)
        Dispatchers.resetMain()
    }
}

/**
 * Stops what [models] are doing and waits until it has ended. A cancelled reader returns from its own thread, and
 * setting or resetting Main while it does fails that test or the next one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun finishWork(models: List<ViewModel>, dispatcher: TestDispatcher) {
    val jobs = models.map { it.viewModelScope.coroutineContext.job }
    jobs.forEach { it.cancel() }
    val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
    dispatcher.scheduler.advanceUntilIdle()
    while (jobs.any { !it.isCompleted }) {
        check(System.nanoTime() < end) { "Work of this test was still running" }
        Thread.sleep(1)
        dispatcher.scheduler.advanceUntilIdle()
    }
}

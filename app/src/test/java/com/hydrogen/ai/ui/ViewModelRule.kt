package com.hydrogen.ai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private var made = 0

    fun <T : ViewModel> keep(viewModel: T): T = viewModel.also { store.put("test-${made++}", it) }

    override fun before() = Dispatchers.setMain(dispatcher)

    override fun after() {
        store.clear()
        dispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
    }
}

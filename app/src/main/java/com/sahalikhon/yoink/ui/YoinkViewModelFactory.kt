package com.sahalikhon.yoink.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.ui.download.DownloadSheetViewModel
import com.sahalikhon.yoink.ui.history.HistoryViewModel
import com.sahalikhon.yoink.ui.home.HomeViewModel
import com.sahalikhon.yoink.ui.queue.QueueViewModel

/**
 * Manual-DI factory for every Part 4 ViewModel.
 *
 * Part 4B: add your entries at the marked spot in [creators] (one `Class to { ... }` line each).
 * Existing entries must not change. Use `viewModel(factory = rememberYoinkViewModelFactory(container))`.
 */
class YoinkViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {

    private val creators: Map<Class<out ViewModel>, () -> ViewModel> = mapOf(
        // ---- Part 4A
        HomeViewModel::class.java to { HomeViewModel(container) },
        DownloadSheetViewModel::class.java to { DownloadSheetViewModel(container) },
        // ---- Part 4B entries go below this line (add a comma after the previous entry)
        QueueViewModel::class.java to { QueueViewModel(container) },
        HistoryViewModel::class.java to { HistoryViewModel(container) }
    )

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val creator = creators[modelClass]
            ?: creators.entries.firstOrNull { modelClass.isAssignableFrom(it.key) }?.value
            ?: throw IllegalArgumentException("No factory entry for ${modelClass.name}")
        return creator() as T
    }
}

@Composable
fun rememberYoinkViewModelFactory(container: AppContainer): YoinkViewModelFactory =
    remember(container) { YoinkViewModelFactory(container) }

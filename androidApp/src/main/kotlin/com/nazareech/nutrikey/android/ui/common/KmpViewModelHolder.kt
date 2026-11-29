package com.nazareech.nutrikey.android.ui.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Thin AndroidX [ViewModel] wrapper retaining a shared pure-KMP StateHolder across configuration
 * changes and guaranteeing `CoroutineScope` cleanup inside [onCleared].
 */
class KmpViewModelWrapper<T : Any>(
    val shared: T,
    private val onClearShared: (T) -> Unit,
) : ViewModel() {

    override fun onCleared() {
        onClearShared(shared)
        super.onCleared()
    }

    companion object {
        fun <T : Any> factory(
            create: () -> T,
            onClear: (T) -> Unit,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM =
                KmpViewModelWrapper(shared = create(), onClearShared = onClear) as VM
        }
    }
}

@Composable
inline fun <reified T : Any> rememberKmpViewModel(
    key: String? = null,
    noinline create: () -> T,
    noinline onClear: (T) -> Unit,
): T {
    val effectiveKey = key ?: T::class.qualifiedName
    val holder: KmpViewModelWrapper<T> = viewModel(
        key = effectiveKey,
        factory = KmpViewModelWrapper.factory(create = create, onClear = onClear),
    )
    return holder.shared
}

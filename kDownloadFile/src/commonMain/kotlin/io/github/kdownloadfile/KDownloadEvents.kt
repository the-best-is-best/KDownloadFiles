package io.github.kdownloadfile

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * What happens to every [downloadFile] and [saveFile] call in the app, wherever it was started.
 *
 * Use it when the code that starts a transfer is not the code that shows it, for example a shared
 * ViewModel starts the download and a SwiftUI, React or Compose screen shows its progress:
 *
 * ```kotlin
 * // shared code
 * downloadFile(url, "report.pdf", id = "report-2025")
 *
 * // any screen
 * val registration = KDownloadEvents.addListener { event ->
 *     when (event) {
 *         is KDownloadEvent.Started -> showLoader(event.id)
 *         is KDownloadEvent.Progress -> showPercent(event.id, event.progress.percent)
 *         is KDownloadEvent.Succeeded -> showDone(event.id, event.path)
 *         is KDownloadEvent.Failed -> showError(event.id, event.error)
 *     }
 * }
 * registration.remove() // when the screen closes
 * ```
 *
 * Events arrive on the coroutine that called [downloadFile] / [saveFile] (the main thread when it
 * was called from the UI or a ViewModel scope).
 */
@OptIn(ExperimentalAtomicApi::class)
object KDownloadEvents {
    private val listeners = AtomicReference<List<(KDownloadEvent) -> Unit>>(emptyList())
    private val flow = MutableSharedFlow<KDownloadEvent>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** The same events as a Flow, for Kotlin code that prefers collecting. */
    val events: SharedFlow<KDownloadEvent> = flow.asSharedFlow()

    /** Adds [listener]; call [KDownloadListenerRegistration.remove] when it is no longer needed. */
    fun addListener(listener: (KDownloadEvent) -> Unit): KDownloadListenerRegistration {
        update { it + listener }
        return KDownloadListenerRegistration { update { list -> list - listener } }
    }

    internal val hasListeners: Boolean
        get() = listeners.load().isNotEmpty() || flow.subscriptionCount.value > 0

    internal fun emit(event: KDownloadEvent) {
        flow.tryEmit(event)
        listeners.load().forEach { listener ->
            // One failing listener must not break the transfer or the other listeners.
            runCatching { listener(event) }
        }
    }

    private inline fun update(change: (List<(KDownloadEvent) -> Unit>) -> List<(KDownloadEvent) -> Unit>) {
        while (true) {
            val current = listeners.load()
            if (listeners.compareAndSet(current, change(current))) return
        }
    }
}

/** Returned by [KDownloadEvents.addListener]. */
class KDownloadListenerRegistration internal constructor(private val onRemove: () -> Unit) {
    fun remove() = onRemove()
}

/** One event of a [downloadFile] or [saveFile] call. [id] is the call's `id` (or a generated one). */
sealed class KDownloadEvent {
    abstract val id: String
    abstract val kind: Kind
    abstract val fileName: String

    enum class Kind { Download, Save }

    class Started internal constructor(
        override val id: String,
        override val kind: Kind,
        override val fileName: String,
    ) : KDownloadEvent()

    class Progress internal constructor(
        override val id: String,
        override val kind: Kind,
        override val fileName: String,
        val progress: KDownloadProgress,
    ) : KDownloadEvent()

    class Succeeded internal constructor(
        override val id: String,
        override val kind: Kind,
        override val fileName: String,
        /** The saved file's path, for [openFile]. */
        val path: String,
    ) : KDownloadEvent()

    class Failed internal constructor(
        override val id: String,
        override val kind: Kind,
        override val fileName: String,
        /** Usually a [KDownloadFileException] such as [KDownloadFileHttpException]. */
        val error: Throwable,
    ) : KDownloadEvent()
}

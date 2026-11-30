package io.github.kdownloadfile.internal

import io.github.kdownloadfile.KDownloadEvent
import io.github.kdownloadfile.KDownloadEvents
import io.github.kdownloadfile.KDownloadProgress
import kotlinx.coroutines.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Runs one [io.github.kdownloadfile.downloadFile] / [io.github.kdownloadfile.saveFile] call: reports
 * progress to the call's own `onProgress` and to the global [KDownloadEvents], and turns the outcome
 * into a [Result].
 */
@OptIn(ExperimentalUuidApi::class)
internal suspend fun runTransfer(
    id: String?,
    kind: KDownloadEvent.Kind,
    fileName: String,
    onProgress: ((KDownloadProgress) -> Unit)?,
    block: suspend (ProgressReporter) -> String,
): Result<String> {
    val transferId = id ?: Uuid.random().toString()
    val events = KDownloadEvents.hasListeners
    if (events) KDownloadEvents.emit(KDownloadEvent.Started(transferId, kind, fileName))

    val reportTo: ((KDownloadProgress) -> Unit)? = when {
        !events -> onProgress
        else -> { progress ->
            onProgress?.invoke(progress)
            KDownloadEvents.emit(KDownloadEvent.Progress(transferId, kind, fileName, progress))
        }
    }

    return try {
        val path = withProgress(reportTo, block)
        if (events) KDownloadEvents.emit(KDownloadEvent.Succeeded(transferId, kind, fileName, path))
        Result.success(path)
    } catch (e: CancellationException) {
        if (events) KDownloadEvents.emit(KDownloadEvent.Failed(transferId, kind, fileName, e))
        throw e
    } catch (e: Throwable) {
        if (events) KDownloadEvents.emit(KDownloadEvent.Failed(transferId, kind, fileName, e))
        Result.failure(e)
    }
}

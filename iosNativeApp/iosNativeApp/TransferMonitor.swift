import Foundation
import kDownloadFileKit

/// Shows every download and save in the app through the library's global listener
/// (`KDownloadFile.shared.addListener`), including the ones started by other rows.
@MainActor
final class TransferMonitor: ObservableObject {
    struct Entry: Identifiable {
        let id: String
        let fileName: String
        let isDownload: Bool
        var status: String
    }

    @Published private(set) var entries: [Entry] = []

    private var registration: KDownloadListenerRegistration?

    init() {
        // The library calls the listener on the main thread.
        registration = KDownloadFile.shared.addListener { [weak self] event in
            MainActor.assumeIsolated { self?.handle(event) }
        }
    }

    deinit {
        registration?.remove()
    }

    private func handle(_ event: FileEvent) {
        let status: String
        switch event {
        case is FileEvent.Started:
            status = "Started"
        case let progress as FileEvent.Progress:
            status = progress.progress.isSizeKnown
                ? "\(progress.progress.percent)%"
                : String(format: "%.1f MB", Double(progress.progress.bytesDone) / 1_048_576)
        case let finished as FileEvent.Finished:
            switch finished.outcome {
            case is FileOutcome.Success: status = "Finished"
            case let http as FileOutcome.HttpError: status = "HTTP \(http.statusCode)"
            case is FileOutcome.NoInternet: status = "No internet"
            case let failed as FileOutcome.Failed: status = "Failed: \(failed.message)"
            default: status = "Finished"
            }
        default:
            return
        }

        if let index = entries.firstIndex(where: { $0.id == event.id }) {
            entries[index].status = status
        } else {
            entries.insert(
                Entry(id: event.id, fileName: event.fileName, isDownload: event.isDownload, status: status),
                at: 0
            )
        }
    }
}

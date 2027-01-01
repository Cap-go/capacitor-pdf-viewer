import Foundation

/// Cancels one PDF load: aborts its download when there is one, and marks its result as unwanted.
final class PdfLoadCancellation: @unchecked Sendable {
    private let lock = NSLock()
    private var cancelled = false
    private var task: URLSessionTask?

    var isCancelled: Bool {
        lock.lock()
        defer { lock.unlock() }
        return cancelled
    }

    /// Resumes `task` unless the load was already cancelled, and lets `cancel()` abort it.
    func start(_ task: URLSessionTask) throws {
        lock.lock()
        defer { lock.unlock() }
        if cancelled {
            throw CancellationError()
        }
        self.task = task
        task.resume()
    }

    func cancel() {
        lock.lock()
        defer { lock.unlock() }
        cancelled = true
        task?.cancel()
        task = nil
    }
}

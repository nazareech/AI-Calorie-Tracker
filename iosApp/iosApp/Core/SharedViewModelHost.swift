import Combine
import Foundation
import Shared

/// Lightweight iOS 16+ `@MainActor` lifecycle host for shared KMP ViewModels exposed via SKIE.
///
/// Subscribes to `SkieSwiftStateFlow<State>` in an async `Task`, publishes immutable state snapshots
/// to SwiftUI, and deterministically cancels the observation `Task` plus invokes the KMP ViewModel's
/// `clear()` coroutine teardown when the host is deallocated.
@MainActor
final class SharedViewModelHost<VM: AnyObject, State>: ObservableObject {
    let viewModel: VM
    @Published private(set) var state: State

    private let onClear: (VM) -> Void
    private let taskBox = ObservationTaskBox()

    init(
        viewModel: VM,
        stateFlow: KeyPath<VM, SkieSwiftStateFlow<State>>,
        onClear: @escaping (VM) -> Void
    ) {
        self.viewModel = viewModel
        let flow = viewModel[keyPath: stateFlow]
        self.state = flow.value
        self.onClear = onClear

        let task = Task { @MainActor [weak self] in
            for await nextState in flow {
                guard let self, !Task.isCancelled else { break }
                self.state = nextState
            }
        }
        taskBox.setTask(task)
    }

    deinit {
        taskBox.cancel()
        onClear(viewModel)
    }
}

private final class ObservationTaskBox {
    private let lock = NSLock()
    private var task: Task<Void, Never>?

    func setTask(_ task: Task<Void, Never>) {
        lock.lock()
        defer { lock.unlock() }
        self.task = task
    }

    func cancel() {
        lock.lock()
        let current = task
        task = nil
        lock.unlock()
        current?.cancel()
    }
}

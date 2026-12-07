import CoreGraphics
import Foundation

/// AI Shot on the Sony picture, kept outside the Sony integration (whose sources are protected):
/// no remote zoom (the photographer zooms the lens), frames and tracking from the live view that
/// CameraView forwards through `SonyRemoteCamera.onImage`, and the settings advice applied through
/// the camera's own confirmed `change(_:to:)`.
@MainActor final class SonyAIShotCamera: ObservableObject, AIShotCamera {
    /// Holds the tracker for frames that arrive outside the main actor.
    private final class TrackerBox: @unchecked Sendable {
        private let lock = NSLock()
        private var value: AIShotTracker?
        var tracker: AIShotTracker? {
            get { lock.lock(); defer { lock.unlock() }; return value }
            set { lock.lock(); value = newValue; lock.unlock() }
        }
    }

    weak var sony: SonyRemoteCamera?
    private let box = TrackerBox()
    /// True while AI Shot's recommended settings are being set.
    @Published private(set) var applyingAdvice = false
    /// The result of the last `applyAdvice`, for the advice card.
    @Published private(set) var adviceResult: String?

    var zoom: Double { 1 }
    var minimumZoom: Double { 1 }
    var maximumZoom: Double { 1 }
    var zoomsByHand: Bool { true }
    func setZoom(_ value:Double) {}
    func attachAIShot(_ tracker:AIShotTracker?) { box.tracker = tracker }

    /// A decoded Sony live-view frame; cheap, any thread.
    nonisolated func ingest(_ image:CGImage) { box.tracker?.ingest(image) }

    func settingsContext(for intent:ShotIntent) -> SettingsContext? {
        guard let sony, sony.isConnected else { return nil }
        return SonyAdvice.context(remote:sony.remote,pending:sony.pendingSettings,intent:intent)
    }

    /// Sets AI Shot's recommended settings one after another, each confirmed by the camera before the next.
    func applyAdvice(_ advice:SettingsAdvice) {
        guard !applyingAdvice, !advice.changes.isEmpty, sony != nil else { return }
        applyingAdvice = true; adviceResult = nil
        Task { @MainActor in
            var applied = 0
            for change in advice.changes {
                guard let sony = self.sony, let value = SonyAdvice.value(remote:sony.remote,change:change) else { continue }
                let setting = SonyAdvice.setting(change.setting)
                guard sony.change(setting,to:value) else { continue }
                await self.waitForConfirmation(setting)
                let now = self.sony?.remote.settings[setting]?.current
                if now == value || SonyAdvice.currentToken(now) == change.to { applied += 1 }
            }
            self.applyingAdvice = false
            let total = advice.changes.count
            if applied == total { self.adviceResult = "Settings applied" }
            else if applied == 0 { self.adviceResult = "The camera did not take these settings" }
            else { self.adviceResult = "\(applied) of \(total) settings applied" }
        }
    }

    func clearAdviceResult() { adviceResult = nil }

    /// Waits until the camera has answered the write (at most about 15 s).
    private func waitForConfirmation(_ setting:SonyRemoteSetting) async {
        for _ in 0..<150 {
            guard let sony, sony.pendingSettings.contains(setting) else { return }
            try? await Task.sleep(nanoseconds:100_000_000)
        }
    }
}

import CoreGraphics
import Foundation

@MainActor final class SonyAIShotCamera: ObservableObject, AIShotCamera {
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
    @Published private(set) var applyingAdvice = false
    @Published private(set) var adviceResult: String?

    var zoom: Double { 1 }
    var minimumZoom: Double { 1 }
    var maximumZoom: Double { 1 }
    var zoomsByHand: Bool { true }
    func setZoom(_ value:Double) {}
    func attachAIShot(_ tracker:AIShotTracker?) { box.tracker = tracker }

    nonisolated func ingest(_ image:CGImage) { box.tracker?.ingest(image) }

    func settingsContext(for intent:ShotIntent) -> SettingsContext? {
        guard let sony, sony.isConnected else { return nil }
        return SonyAdvice.context(remote:sony.remote,pending:sony.pendingSettings,intent:intent)
    }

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

    private func waitForConfirmation(_ setting:SonyRemoteSetting) async {
        for _ in 0..<150 {
            guard let sony, sony.pendingSettings.contains(setting) else { return }
            try? await Task.sleep(nanoseconds:100_000_000)
        }
    }
}

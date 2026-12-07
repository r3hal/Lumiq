import Foundation

/// Connects AI Shot's settings advice to the Sony: which values the AI may pick (only those the camera
/// reports for this lens and mode right now) and the camera value for each recommended change.
/// Mirrors android/.../sony/SonyAdvice.kt.
enum SonyAdvice {
    static func setting(_ a:AdviceSetting) -> SonyRemoteSetting {
        switch a {
        case .iso: return .iso
        case .aperture: return .aperture
        case .shutter: return .shutter
        case .whiteBalance: return .whiteBalance
        case .compensation: return .compensation
        }
    }

    /// The text the AI sees for a camera value. White balance modes that need a color temperature are left
    /// out (the AI picks modes only), and so is exposure compensation whose EV step the camera did not report.
    static func token(_ value:SonySettingValue) -> String? {
        switch value {
        case .text(let s): return s.trimmingCharacters(in:.whitespaces).isEmpty ? nil : s
        case .whiteBalance(let mode,let temperature): return temperature == nil ? mode : nil
        case .compensation(let index,let step): return SonySettingValue.ev(index:index,step:step).map(SettingsAdviceLogic.evToken)
        }
    }

    static func currentToken(_ value:SonySettingValue?) -> String? {
        guard let value else { return nil }
        if case .whiteBalance(let mode,_) = value { return mode }
        return token(value)
    }

    /// What the AI may change now, or nil when the app can change nothing (then no advice is asked for).
    static func context(remote:SonyRemoteSnapshot,pending:Set<SonyRemoteSetting>,intent:ShotIntent) -> SettingsContext? {
        var options: [(AdviceSetting,[String])] = []
        var current: [AdviceSetting:String] = [:]
        var locked = Set<AdviceSetting>()
        for a in AdviceSetting.allCases {
            let s = setting(a)
            let state = remote.settings[s]
            if let token = currentToken(state?.current) { current[a] = token }
            switch remote.status(s,pending:pending.contains(s)) {
            case .available:
                var seen = Set<String>()
                let values = (state?.choices ?? []).compactMap(token).filter { seen.insert($0).inserted }
                if !values.isEmpty { options.append((a,values)) }
            case .temporarilyUnavailable:
                if a != .whiteBalance { locked.insert(a) }
            default: break
            }
        }
        guard !options.isEmpty || !locked.isEmpty else { return nil }
        return SettingsContext(intent:intent,mode:remote.telemetry.mode,current:current,options:options,locked:locked)
    }

    /// The camera's own value for a recommended change, if it is still offered.
    static func value(remote:SonyRemoteSnapshot,change:SettingChange) -> SonySettingValue? {
        remote.settings[setting(change.setting)]?.choices.first { token($0) == change.to }
    }
}

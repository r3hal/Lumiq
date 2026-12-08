import Foundation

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

    static func value(remote:SonyRemoteSnapshot,change:SettingChange) -> SonySettingValue? {
        remote.settings[setting(change.setting)]?.choices.first { token($0) == change.to }
    }
}

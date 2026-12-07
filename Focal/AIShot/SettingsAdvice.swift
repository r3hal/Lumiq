import Foundation

/// Camera-settings advice for AI Shot on a camera whose exposure the app can set (a Sony over Wi-Fi).
/// The AI sees the view, what the photographer wants to shoot, and the values this camera, lens and mode
/// allow right now; it may only pick from those values. Mirrors android/.../aishot/SettingsAdvice.kt.
enum ShotIntent: String, CaseIterable, Identifiable, Sendable {
    case auto, portrait, motion, landscape, night, detail
    var id: String { rawValue }
    var label: String { rawValue.prefix(1).uppercased() + rawValue.dropFirst() }
    var brief: String {
        switch self {
        case .auto: return "Work out what the photo is about and set the camera for that."
        case .portrait: return "A portrait: blurred background with a wide aperture, sharp eyes, natural skin tones."
        case .motion: return "Something moving: a fast shutter speed (1/500 s or faster) to freeze it; raise ISO if needed."
        case .landscape: return "A landscape: sharp from front to back (about f/8 to f/11) at the lowest clean ISO."
        case .night: return "Low light, handheld: the widest aperture, a shutter speed that is still safe handheld (about 1/60 s), then raise ISO."
        case .detail: return "A close-up detail: enough depth of field (about f/5.6 to f/8) and a shutter fast enough to avoid shake."
        }
    }
}

enum AdviceSetting: String, CaseIterable, Sendable {
    case iso, aperture, shutter, whiteBalance = "white_balance", compensation
    var key: String { rawValue }
}

/// What the AI may choose from: the settings the app can change right now, each with its allowed values.
struct SettingsContext: Equatable, Sendable {
    var intent: ShotIntent
    /// The camera's exposure mode as it reports it, e.g. "Aperture" or "Program Auto".
    var mode: String?
    var current: [AdviceSetting:String]
    /// Only settings the camera lets the app write now (in AdviceSetting order); values are exact camera tokens.
    var options: [(AdviceSetting,[String])]
    /// Settings the camera has but does not let the app change in this mode (e.g. aperture in Program Auto).
    var locked: Set<AdviceSetting> = []

    func values(_ setting:AdviceSetting) -> [String]? { options.first { $0.0 == setting }?.1 }

    static func == (a:SettingsContext,b:SettingsContext) -> Bool {
        a.intent == b.intent && a.mode == b.mode && a.current == b.current && a.locked == b.locked &&
            a.options.map { $0.0 } == b.options.map { $0.0 } && a.options.map { $0.1 } == b.options.map { $0.1 }
    }
}

struct SettingChange: Equatable, Sendable {
    var setting: AdviceSetting
    var from: String?
    var to: String
    var label: String { SettingsAdviceLogic.display(setting,to) }
}

struct SettingsAdvice: Equatable, Sendable {
    var scene: String
    var changes: [SettingChange]
    var why: String
    /// Dial letter (M, A, S or P) when the current mode keeps a needed setting locked.
    var modeHint: String?
    var isEmpty: Bool { changes.isEmpty && modeHint == nil }
}

enum SettingsAdviceLogic {
    static let scenes = ["portrait","motion","landscape","night","detail","general"]
    static let modes = ["M":"Manual","A":"Aperture","S":"Shutter","P":"Program Auto"]

    /// Added to the AI Shot prompt when the camera's settings can be set.
    static func prompt(_ c:SettingsContext) -> String {
        // No string literals inside interpolations: scripts/validate_structure.py audits delimiters lexically.
        let quote = "\"", comma = ", ", bar = "|"
        let mode = c.mode ?? "unknown"
        var text = "\nThis view comes from a camera in exposure mode \(quote)\(mode)\(quote). The photographer is shooting: \(c.intent.brief)\n"
        text += "Also recommend camera settings for this photo. Choose each value ONLY from its list (exact text). "
        text += "Leave a setting out to keep it as it is; only change what helps.\n"
        for (setting,values) in c.options {
            let list = values.map { "\(quote)\($0)\(quote)" }.joined(separator:comma)
            let key = setting.key
            var line = "- \(key): [\(list)]"
            if let now = c.current[setting] { line += " (now: \(now))" }
            text += "\(line)\n"
        }
        let locked = AdviceSetting.allCases.filter { c.locked.contains($0) && c.values($0) == nil }
        if !locked.isEmpty {
            let names = locked.map(\.key).joined(separator:comma)
            text += "These cannot be changed in the current mode: \(names). "
            text += "If one of them matters for this photo, set \"mode\" to the dial letter that allows it (M, A, S or P); otherwise null.\n"
        }
        let dots = "..."
        let keys = c.options.map { "\(quote)\($0.0.key)\(quote): \(quote)\(dots)\(quote)" }.joined(separator:comma)
        let sceneList = scenes.joined(separator:bar)
        text += "Add to the JSON: \"scene\": \"\(sceneList)\", \"settings\": {\(keys)}, "
        text += "\"mode\": null, \"why\": \"why these settings, max 12 words\""
        return text
    }

    /// The advice in a model's (or the Lumiq server's) JSON answer, checked against what the camera allows.
    static func parse(_ root:[String:Any],_ c:SettingsContext) -> SettingsAdvice? {
        let settings = root["settings"] as? [String:Any]
        var changes: [SettingChange] = []
        if let settings {
            for (setting,options) in c.options {
                guard let raw = settings[setting.key], !(raw is NSNull), let value = match(setting,raw,options) else { continue }
                let now = c.current[setting]
                if now == value { continue }
                changes.append(.init(setting:setting,from:now,to:value))
            }
        }
        let letter = (root["mode"] as? String)?.trimmingCharacters(in:.whitespaces).uppercased()
        let validLetter = letter.flatMap { modes[$0] != nil ? $0 : nil }
        let hint = validLetter.flatMap { sameMode($0,c.mode) ? nil : $0 }
        let sceneText = (root["scene"] as? String)?.trimmingCharacters(in:.whitespaces).lowercased() ?? ""
        let scene = scenes.contains(sceneText) ? sceneText : "general"
        let why = clean(root["why"] as? String ?? "",90)
        guard settings != nil || validLetter != nil else { return nil }
        return .init(scene:scene,changes:changes,why:why,modeHint:hint)
    }

    private static func sameMode(_ letter:String,_ mode:String?) -> Bool {
        guard let m = mode?.lowercased() else { return false }
        switch letter {
        case "M": return m.hasPrefix("manual")
        case "A": return m.hasPrefix("aperture")
        case "S": return m.hasPrefix("shutter")
        case "P": return m.hasPrefix("program")
        default: return false
        }
    }

    /// The allowed value the AI meant, or nil. Never returns anything outside `options`.
    static func match(_ setting:AdviceSetting,_ raw:Any,_ options:[String]) -> String? {
        let text: String
        if let n = raw as? NSNumber { text = n.stringValue } else if let s = raw as? String { text = s } else { return nil }
        let trimmed = text.trimmingCharacters(in:.whitespaces)
        guard !trimmed.isEmpty, !options.isEmpty else { return nil }
        if let exact = options.first(where: { $0 == trimmed }) { return exact }
        switch setting {
        case .compensation:
            guard let wanted = number(trimmed) else { return nil }
            let best = options.compactMap { o in number(o).map { (o,$0) } }.min { abs($0.1-wanted) < abs($1.1-wanted) }
            guard let best, abs(best.1-wanted) < 0.2 else { return nil }
            return best.0
        case .aperture:
            var t = trimmed.lowercased()
            if t.hasPrefix("f/") { t.removeFirst(2) } else if t.hasPrefix("f") { t.removeFirst() }
            guard let wanted = number(t) else { return nil }
            return options.first { o in number(o).map { abs($0-wanted) < 0.01 } ?? false }
        default:
            let key = normalize(setting,trimmed)
            return options.first { normalize(setting,$0) == key }
        }
    }

    private static func normalize(_ setting:AdviceSetting,_ text:String) -> String {
        var t = text.lowercased().replacingOccurrences(of:"″",with:"\"").replacingOccurrences(of:"”",with:"\"")
            .replacingOccurrences(of:"''",with:"\"").replacingOccurrences(of:" ",with:"")
        switch setting {
        case .iso: if t.hasPrefix("iso") { t.removeFirst(3) }
        case .shutter:
            if t.hasSuffix("sec") { t.removeLast(3) } else if t.hasSuffix("s") { t.removeLast() }
            if t.hasSuffix("\"") { t.removeLast() }
        default: break
        }
        return t
    }

    private static func number(_ text:String) -> Double? {
        var t = text.trimmingCharacters(in:.whitespaces)
        if t.lowercased().hasSuffix("ev") { t.removeLast(2) }
        return Double(t.trimmingCharacters(in:.whitespaces).replacingOccurrences(of:"+",with:""))
    }

    /// How a value is shown to the photographer.
    static func display(_ setting:AdviceSetting,_ value:String) -> String {
        switch setting {
        case .aperture: return "f/\(value)"
        case .iso: return value.lowercased() == "auto" ? "ISO auto" : "ISO \(value)"
        case .shutter: return value.hasSuffix("\"") ? "\(value.dropLast()) s" : "\(value) s"
        case .compensation: return "\(value.hasPrefix("-") || value.hasPrefix("+") ? value : "+"+value) EV"
        case .whiteBalance: return value
        }
    }

    /// Exposure compensation as an allowed-value token ("+0.7").
    static func evToken(_ ev:Double) -> String {
        let text = String(format:"%+.1f",ev)
        return text == "-0.0" ? "+0.0" : text
    }

    static func modeName(_ letter:String) -> String { modes[letter] ?? letter }

    private static func clean(_ text:String,_ maximum:Int) -> String {
        let flat = text.components(separatedBy:.controlCharacters).joined(separator:" ")
            .split(whereSeparator:\.isWhitespace).joined(separator:" ")
        return flat.count > maximum ? String(flat.prefix(maximum-1))+"…" : flat
    }
}

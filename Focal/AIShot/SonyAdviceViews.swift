import SwiftUI

/// "What are you shooting?" for the Sony: AI Shot recommends settings for the chosen kind of photo.
struct ShotIntentPicker: View {
    @Binding var intent: ShotIntent

    var body: some View {
        ScrollView(.horizontal,showsIndicators:false) {
            HStack(spacing:6) {
                ForEach(ShotIntent.allCases) { item in
                    let active = item == intent
                    Button { intent = item } label: {
                        Text(item.label)
                            .font(.system(size:13,weight:active ? .semibold : .medium))
                            .foregroundStyle(active ? Color.white : Palette.text)
                            .padding(.horizontal,12).frame(height:32)
                            .background(active ? Brand.iris.opacity(0.75) : Color.black.opacity(0.55),in:Capsule())
                            .overlay(Capsule().stroke(active ? Brand.softIris : Color.white.opacity(0.14),lineWidth:0.5))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Shooting \(item.label)")
                    .accessibilityAddTraits(active ? .isSelected : [])
                }
            }.padding(.horizontal,12)
        }
    }
}

/// AI Shot's recommended Sony settings, with one tap to set them on the camera.
struct SonyAdviceCard: View {
    let advice: SettingsAdvice
    @ObservedObject var sony: SonyAIShotCamera
    @State private var hidden = false

    var body: some View {
        ZStack {
        if !hidden {
            VStack(alignment:.leading,spacing:6) {
                HStack {
                    Text("Settings for \(advice.scene == "general" ? "this shot" : advice.scene)")
                        .font(.system(size:13,weight:.semibold)).foregroundStyle(Palette.text)
                    Spacer()
                    Button { hidden = true } label: {
                        Image(systemName:"xmark").font(.system(size:12,weight:.semibold)).foregroundStyle(Palette.muted).frame(width:28,height:28)
                    }.buttonStyle(.plain).accessibilityLabel("Hide settings")
                }
                if advice.changes.isEmpty {
                    Text("Your settings already suit this shot.").font(.system(size:13)).foregroundStyle(Palette.muted)
                } else {
                    Text(advice.changes.map(\.label).joined(separator:"  ·  "))
                        .font(.system(size:15,weight:.semibold)).foregroundStyle(Color.white)
                }
                if !advice.why.isEmpty {
                    Text(advice.why).font(.system(size:12)).foregroundStyle(Palette.muted).lineLimit(2)
                }
                if let letter = advice.modeHint {
                    Text("Turn the mode dial to \(letter) (\(SettingsAdviceLogic.modeName(letter))) for full control.")
                        .font(.system(size:12,weight:.medium)).foregroundStyle(Color.orange)
                }
                if !advice.changes.isEmpty {
                    HStack(spacing:10) {
                        Button { sony.applyAdvice(advice) } label: {
                            ZStack {
                                if sony.applyingAdvice { ProgressView().tint(.white) }
                                else { Text(sony.adviceResult == nil ? "Apply" : "Apply again").font(.system(size:13,weight:.semibold)).foregroundStyle(Color.white) }
                            }
                            .padding(.horizontal,16).frame(height:34)
                            .background(LinearGradient(colors:[Color(red:0x7B/255.0,green:0x67/255.0,blue:0xF0/255.0),Brand.iris],startPoint:.topLeading,endPoint:.bottomTrailing),in:Capsule())
                        }
                        .buttonStyle(.plain).disabled(sony.applyingAdvice).accessibilityLabel("Apply settings")
                        if let result = sony.adviceResult {
                            Text(result).font(.system(size:12,weight:.medium))
                                .foregroundStyle(result == "Settings applied" ? Palette.mint : Color.orange).lineLimit(2)
                        }
                    }
                }
            }
            .padding(.leading,14).padding(.trailing,8).padding(.vertical,10)
            .frame(maxWidth:380,alignment:.leading)
            .background(Color(red:0x14/255.0,green:0x14/255.0,blue:0x20/255.0).opacity(0.65),in:RoundedRectangle(cornerRadius:18))
            .overlay(RoundedRectangle(cornerRadius:18).stroke(Color.white.opacity(0.14),lineWidth:0.5))
        }
        }
        .onAppear { sony.clearAdviceResult() }
        .onChange(of:advice) { _, _ in hidden = false; sony.clearAdviceResult() }
    }
}

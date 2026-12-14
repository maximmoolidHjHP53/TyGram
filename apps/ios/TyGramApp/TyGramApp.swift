import SwiftUI

@main
struct TyGramApp: App {
    var body: some Scene {
        WindowGroup {
            VStack(spacing: 12) {
                Text("TyGram").font(.largeTitle).bold()
                Text("SwiftUI + Rust Core StaticLib Ready").font(.subheadline).foregroundColor(.secondary)
            }.padding()
        }
    }
}

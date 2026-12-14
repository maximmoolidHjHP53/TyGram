import SwiftUI

final class RustCoreBridge {
    static func engineStatus() -> String {
        guard let ptr = tygram_rust_version_c() else { return "Rust Core Ready" }
        let str = String(cString: ptr)
        tygram_rust_free_str(ptr)
        return str
    }

    static func rankThread(likes: Int32, replies: Int32, reposts: Int32, ageMinutes: Int64, isVerified: Bool) -> Int64 {
        return tygram_rust_rank_score(likes, replies, reposts, ageMinutes, isVerified)
    }
}

@main
struct TyGramApp: App {
    var body: some Scene {
        WindowGroup {
            VStack(spacing: 12) {
                Text("TyGram").font(.largeTitle).bold()
                Text(RustCoreBridge.engineStatus()).font(.subheadline).foregroundColor(.secondary)
                Text("Sample Rank Score: \(RustCoreBridge.rankThread(likes: 310, replies: 42, reposts: 18, ageMinutes: 2, isVerified: true))")
                    .font(.caption)
                    .foregroundColor(.blue)
            }.padding()
        }
    }
}

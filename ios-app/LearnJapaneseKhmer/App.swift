import SwiftUI
import WebKit
import AVFoundation

@main
struct LearnJapaneseKhmerApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
                .ignoresSafeArea(.container, edges: .all)
        }
    }
}

struct ContentView: UIViewRepresentable {
    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.userContentController.add(context.coordinator, name: "iosTTS")

        let webView = WKWebView(frame: .zero, configuration: config)
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.isOpaque = false
        webView.backgroundColor = UIColor(red: 0.745, green: 0.071, blue: 0.235, alpha: 1.0)

        if let htmlURL = Bundle.main.url(forResource: "index", withExtension: "html") {
            webView.loadFileURL(htmlURL, allowingReadAccessTo: htmlURL.deletingLastPathComponent())
        }
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKScriptMessageHandler {
        private let synthesizer = AVSpeechSynthesizer()

        override init() {
            super.init()
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [.duckOthers])
            try? AVAudioSession.sharedInstance().setActive(true)
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "iosTTS",
                  let body = message.body as? [String: Any],
                  let text = body["text"] as? String,
                  !text.isEmpty else { return }

            let rawRate = (body["rate"] as? Double) ?? 1.0
            let avRate: Float = rawRate < 0.85 ? 0.36 : 0.48

            DispatchQueue.main.async {
                if self.synthesizer.isSpeaking {
                    self.synthesizer.stopSpeaking(at: .immediate)
                }
                let utterance = AVSpeechUtterance(string: text)
                utterance.voice = AVSpeechSynthesisVoice(language: "ja-JP")
                utterance.rate = avRate
                utterance.pitchMultiplier = 1.0
                utterance.volume = 1.0
                self.synthesizer.speak(utterance)
            }
        }
    }
}

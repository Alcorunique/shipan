import UIKit
import AVFoundation
import Speech

final class Dictation {
    private let engine = AVAudioEngine()
    private let request = SFSpeechAudioBufferRecognitionRequest()
    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "zh-CN"))
    private var task: SFSpeechRecognitionTask?
    private var completion: ((String?) -> Void)?
    private var latest = ""
    private var tapped = false
    private var alert: UIAlertController?

    func begin(_ vc: UIViewController, completion: @escaping (String?) -> Void) {
        self.completion = completion
        SFSpeechRecognizer.requestAuthorization { [weak self] access in
            AVAudioSession.sharedInstance().requestRecordPermission { granted in
                DispatchQueue.main.async {
                    guard granted, access == .authorized else { self?.finish(nil); return }
                    self?.record(vc)
                }
            }
        }
    }
    private func record(_ vc: UIViewController) {
        guard let recognizer, recognizer.isAvailable else { finish(nil); return }
        let panel = UIAlertController(title: "请说出这餐吃了什么", message: "正在听…", preferredStyle: .alert)
        panel.addAction(UIAlertAction(title: "取消", style: .cancel) { [weak self] _ in self?.finish("") })
        panel.addAction(UIAlertAction(title: "完成", style: .default) { [weak self] _ in self?.finish(self?.latest) })
        do {
            let audio = AVAudioSession.sharedInstance()
            try audio.setCategory(.record, mode: .measurement)
            try audio.setActive(true)
            request.shouldReportPartialResults = true
            request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
            let input = engine.inputNode
            let format = input.outputFormat(forBus: 0)
            guard format.channelCount > 0, format.sampleRate > 0 else { finish(nil); return }
            input.installTap(onBus: 0, bufferSize: 1024, format: format) { [request] buffer, _ in request.append(buffer) }
            tapped = true
            try engine.start()
            alert = panel
            vc.present(panel, animated: true)
            task = recognizer.recognitionTask(with: request) { [weak self] result, error in
                DispatchQueue.main.async {
                    guard let self, self.completion != nil else { return }
                    if let result {
                        self.latest = result.bestTranscription.formattedString
                        self.alert?.message = self.latest
                    }
                    if error != nil || result?.isFinal == true { self.finish(self.latest.isEmpty ? nil : self.latest) }
                }
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 45) { [weak self] in self?.finish(self?.latest) }
        } catch { finish(nil) }
    }
    private func finish(_ text: String?) {
        guard let done = completion else { return }
        completion = nil
        engine.stop()
        if tapped { engine.inputNode.removeTap(onBus: 0) }
        request.endAudio()
        task?.cancel()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        alert?.dismiss(animated: true)
        done(text)
    }
}

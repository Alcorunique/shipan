import UIKit
import ShipanKit
import UniformTypeIdentifiers
import AVFoundation
import PhotosUI
import Speech
import Security

typealias TextCallback = (String) -> KotlinUnit
typealias ReplyCallback = (KotlinInt, String) -> KotlinUnit

final class AppleHost: NSObject, ShipanKit.Platform {
    weak var window: UIWindow?
    var preview = false
    private var prefix: String { preview ? "preview." : "shipan." }
    var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "" }
    func preference(key: String) -> String? { UserDefaults.standard.string(forKey: prefix + key) }
    func setPreference(key: String, value: String) { UserDefaults.standard.set(value, forKey: prefix + key) }

    private func file(_ book: Int32) throws -> URL {
        let dir = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                              appropriateFor: nil, create: true)
        return dir.appendingPathComponent("\(prefix)ledger-\(book).json")
    }
    func readRows(book: Int32) -> String? {
        do {
            let url = try file(book)
            if !FileManager.default.fileExists(atPath: url.path) { return "{}" }
            return try String(contentsOf: url, encoding: .utf8)
        } catch { return nil }
    }
    func writeRows(book: Int32, rows: String, replace: Bool) -> Bool {
        do {
            let decoder = JSONDecoder()
            var changes = try decoder.decode([String:String].self, from: Data(rows.utf8))
            if !replace {
                guard let previous = readRows(book: book) else { return false }
                let original = try decoder.decode([String:String].self, from: Data(previous.utf8))
                changes.merge(original) { update, _ in update }
            }
            try JSONEncoder().encode(changes).write(to: file(book), options: [.atomic, .completeFileProtection])
            return true
        } catch { return false }
    }
    func notice(message: String) {
        DispatchQueue.main.async { [weak self] in
            guard let window = self?.window else { return }
            let label = UILabel()
            label.text = "  " + message + "  "
            label.textAlignment = .center
            label.font = .systemFont(ofSize: 14)
            label.textColor = .white
            label.numberOfLines = 0
            label.backgroundColor = .black.withAlphaComponent(0.9)
            label.layer.cornerRadius = 10
            label.clipsToBounds = true
            let width = window.bounds.width - 48
            let height = label.sizeThatFits(CGSize(width: width, height: 200)).height + 24
            label.frame = CGRect(x: 24, y: window.bounds.height - 128 - height, width: width, height: height)
            window.addSubview(label)
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { label.removeFromSuperview() }
        }
    }
    private var top: UIViewController? {
        var vc = window?.rootViewController
        while let next = vc?.presentedViewController { vc = next }
        return vc
    }
    private var backupHandler: TextCallback?
    private var exportFile: URL?
    private var photoHandler: TextCallback?
    private var speech: Dictation?
    func pickBackup(done: @escaping TextCallback) {
        backupHandler = done
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.json,.plainText], asCopy: true)
        picker.delegate = self
        top?.present(picker, animated: true)
    }
    func exportBackup(name: String, data: String) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(name)
        do {
            try Data(data.utf8).write(to: url, options: [.atomic,.completeFileProtection])
            exportFile = url
            let picker = UIDocumentPickerViewController(forExporting: [url], asCopy: true)
            picker.delegate = self
            top?.present(picker, animated: true)
        } catch { notice(message: "导出失败，请重试。") }
    }
    func pickPhoto(camera: Bool, done: @escaping TextCallback) {
        if camera {
            guard UIImagePickerController.isSourceTypeAvailable(.camera) else {
                notice(message: "相机不可用，请从相册选择。")
                return
            }
            AVCaptureDevice.requestAccess(for: .video) { [weak self] allowed in
                DispatchQueue.main.async {
                    guard allowed else { self?.notice(message: "请在设置里允许使用相机。"); return }
                    self?.photoHandler = done
                    let picker = UIImagePickerController()
                    picker.sourceType = .camera
                    picker.delegate = self
                    self?.top?.present(picker, animated: true)
                }
            }
        } else {
            photoHandler = done
            var config = PHPickerConfiguration()
            config.selectionLimit = 1
            config.filter = .images
            let picker = PHPickerViewController(configuration: config)
            picker.delegate = self
            top?.present(picker, animated: true)
        }
    }
    private func finishPhoto(_ image: UIImage?) {
        defer { photoHandler = nil }
        guard let image, image.size.width > 0, image.size.height > 0 else {
            notice(message: "图片读取失败，请重试。"); return
        }
        let scale = min(1,1280 / max(image.size.width,image.size.height))
        let size = CGSize(width: image.size.width*scale, height: image.size.height*scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let bytes = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.85) { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
        _ = photoHandler?(bytes.base64EncodedString())
    }
    func dictate(done: @escaping TextCallback) {
        guard let vc = top, speech == nil else { return }
        speech = Dictation()
        speech?.begin(vc) { [weak self] text in
            self?.speech = nil
            if let text { _ = done(text) }
            else { self?.notice(message: "语音不可用，请检查权限或改用文字。") }
        }
    }
}

extension AppleHost: UIDocumentPickerDelegate {
    private func clearPicker() {
        if let file = exportFile { try? FileManager.default.removeItem(at: file) }
        exportFile = nil
        backupHandler = nil
    }
    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { clearPicker() }
    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        defer { clearPicker() }
        if exportFile != nil { notice(message: "已导出当前账本"); return }
        guard let url = urls.first, let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize,
              size > 0, size <= 16*1024*1024, let text = try? String(contentsOf: url, encoding: .utf8) else {
            notice(message: "请选择 16 MB 以内的 JSON 备份。"); return
        }
        _ = backupHandler?(text)
    }
}

extension AppleHost: UIImagePickerControllerDelegate, UINavigationControllerDelegate, PHPickerViewControllerDelegate {
    func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
        photoHandler = nil
        picker.dismiss(animated: true)
    }
    func imagePickerController(_ picker: UIImagePickerController,
                               didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey:Any]) {
        picker.dismiss(animated: true) { self.finishPhoto(info[.originalImage] as? UIImage) }
    }
    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let provider = results.first?.itemProvider else { photoHandler = nil; return }
        provider.loadObject(ofClass: UIImage.self) { [weak self] object, _ in
            DispatchQueue.main.async { self?.finishPhoto(object as? UIImage) }
        }
    }
}

extension AppleHost {
    private var query: [String:Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "cn.shipan.app",
         kSecAttrAccount as String: "deepseek"]
    }
    private func key() -> String? {
        var fields = query
        fields[kSecReturnData as String] = true
        var result: CFTypeRef?
        guard SecItemCopyMatching(fields as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }
    func hasKey() -> Bool { key() != nil }
    func storeKey(token: String) -> Bool {
        if token.isEmpty {
            let code = SecItemDelete(query as CFDictionary)
            return code == errSecSuccess || code == errSecItemNotFound
        }
        let values: [String:Any] = [kSecValueData as String: Data(token.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        let status = SecItemUpdate(query as CFDictionary, values as CFDictionary)
        if status == errSecItemNotFound {
            return SecItemAdd(query.merging(values) { _,new in new } as CFDictionary, nil) == errSecSuccess
        }
        return status == errSecSuccess
    }
    func host(url: String) -> String? {
        guard let target = URL(string: url), target.scheme?.lowercased() == "https",
              target.user == nil, target.password == nil, let host = target.host, !host.isEmpty else { return nil }
        return host
    }
    func post(url: String, body: String, jpeg: Bool, authenticated: Bool, done: @escaping ReplyCallback) {
        guard host(url: url) != nil, let endpoint = URL(string: url) else { _ = done(KotlinInt(int: 0),""); return }
        var request = URLRequest(url: endpoint, timeoutInterval: 50)
        request.httpMethod = "POST"
        request.setValue(jpeg ? "image/jpeg" : "application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.httpBody = jpeg ? Data(base64Encoded: body) : Data(body.utf8)
        if authenticated {
            guard url == "https://api.deepseek.com/chat/completions", let token = key() else {
                _ = done(KotlinInt(int: 401),""); return
            }
            request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        }
        let session = URLSession(configuration: .ephemeral, delegate: NoRedirect(), delegateQueue: nil)
        session.dataTask(with: request) { data, response, _ in
            defer { session.finishTasksAndInvalidate() }
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            guard let data, data.count <= 512*1024 else { _ = done(KotlinInt(int: 0),""); return }
            _ = done(KotlinInt(int: Int32(status)), String(data: data, encoding: .utf8) ?? "")
        }.resume()
    }
}

private final class NoRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

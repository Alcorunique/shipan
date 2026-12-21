import UIKit
import ShipanKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private let host = AppleHost()

    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let window = UIWindow(frame: UIScreen.main.bounds)
        var tab: Int32 = 0
        #if DEBUG && targetEnvironment(simulator)
        // UI smoke runs use a separate container, never the user's personal book.
        if let value = ProcessInfo.processInfo.environment["SHIPAN_PREVIEW"], let index = Int32(value),
           (0...4).contains(index) {
            host.preview = true
            host.setPreference(key: "profileReady", value: "true")
            host.setPreference(key: "demo", value: "true")
            tab = index
        }
        #endif
        window.rootViewController = MainKt.mainController(host: host, startTab: tab)
        host.window = window
        self.window = window
        window.makeKeyAndVisible()
        return true
    }
}

import Nucleo
import UIKit
import UserNotifications

/// La app entera está en Kotlin. Aquí solo se conecta con lo que iOS le pide a cada app.
@main
final class AppDelegate: UIResponder, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        Main.shared.start(ort: OrtEngine())
        return true
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    @MainActor
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        Main.shared.showUpdate()
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        // Antes que la pantalla, para que abra directo en la foto recibida.
        receive(options.urlContexts)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = Main.shared.screen()
        window.makeKeyAndVisible()
        self.window = window
    }

    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) { receive(contexts) }
    func sceneWillEnterForeground(_ scene: UIScene) { Main.shared.refresh() }

    /// Una foto que se abre en Contraluz desde otra app.
    private func receive(_ contexts: Set<UIOpenURLContext>) {
        if let photo = contexts.first?.url { Main.shared.open(url: photo) }
    }
}

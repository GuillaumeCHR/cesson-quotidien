import Shared
import SwiftUI

// Tout l'écran vient du module partagé (android/shared, EntreeIos.kt) : ce fichier ne fait que l'afficher.
@main
struct CessonApp: App {
    var body: some Scene {
        WindowGroup {
            EcranCompose()
                .ignoresSafeArea()
        }
    }
}

struct EcranCompose: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        EntreeIosKt.CessonViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

import BackgroundTasks
import Shared
import SwiftUI
import UIKit
import WidgetKit

// Tout l'écran vient du module partagé (android/shared, EntreeIos.kt). Ce fichier l'affiche et lui transmet ce que seul
// Swift reçoit d'iOS : le jeton de notification, les réveils en arrière-plan et la présence du widget.
@main
struct CessonApp: App {
    @UIApplicationDelegateAdaptor(Delegue.self) private var delegue
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Racine()
        }
        .onChange(of: phase) { nouvelle in
            switch nouvelle {
            case .active:
                WidgetCenter.shared.getCurrentConfigurations { reponse in
                    guard case let .success(poses) = reponse else { return }
                    DispatchQueue.main.async { AppIos.shared.widgetPose(pose: !poses.isEmpty) }
                }
            case .background: Delegue.demanderReveil()
            default: break
            }
        }
    }
}

final class Delegue: NSObject, UIApplicationDelegate {
    private static let tache = "com.yogistudio.cesson.actualiser"

    func application(_ application: UIApplication, didFinishLaunchingWithOptions _: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        AppIos.shared.demarrer { WidgetCenter.shared.reloadAllTimelines() }
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.tache, using: .main) { tache in
            Self.demanderReveil()
            AppIos.shared.reveiller { tache.setTaskCompleted(success: true) }
        }
        return true
    }

    /// Filet de sécurité, quand iOS le veut bien (jamais à heure fixe) : les réveils de notre serveur font l'essentiel.
    static func demanderReveil() {
        let demande = BGAppRefreshTaskRequest(identifier: tache)
        demande.earliestBeginDate = Date(timeIntervalSinceNow: 2 * 3600)
        try? BGTaskScheduler.shared.submit(demande)
    }

    func application(_: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken jeton: Data) {
        AppIos.shared.jetonRecu(jeton: jeton.map { String(format: "%02x", $0) }.joined())
    }

    func application(_: UIApplication, didReceiveRemoteNotification _: [AnyHashable: Any],
                     fetchCompletionHandler fini: @escaping (UIBackgroundFetchResult) -> Void) {
        AppIos.shared.reveiller { fini(.newData) }
    }
}

struct Racine: View {
    var body: some View {
        #if DEBUG
        // Captures de la CI : le widget ne peut pas y être posé sur l'écran d'accueil.
        if UserDefaults.standard.string(forKey: "ecran") == "widget" { ApercuWidget() } else { EcranCompose().ignoresSafeArea() }
        #else
        EcranCompose().ignoresSafeArea()
        #endif
    }
}

struct EcranCompose: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        EntreeIosKt.CessonViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

#if DEBUG
/// Le contenu préparé par l'app au lancement précédent, puis l'exemple de la galerie, aux tailles d'un iPhone 13.
private struct ApercuWidget: View {
    private let reel = ContenuWidget.lire()

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Text("\(reel.count) heures préparées")
                ForEach([reel.first, reel.last, .exemple].compactMap { $0 }, id: \.date) { c in
                    cadre(WidgetMoyen(contenu: c), largeur: 338)
                }
                HStack(spacing: 22) {
                    if let c = reel.first { cadre(WidgetPetit(contenu: c), largeur: 158) }
                    cadre(WidgetPetit(contenu: .exemple), largeur: 158)
                }
            }
            .frame(maxWidth: .infinity)
        }
        .background(Color.gray)
    }

    private func cadre(_ vue: some View, largeur: CGFloat) -> some View {
        vue.padding(16).frame(width: largeur, height: 158)
            .background(Color("FondWidget"), in: RoundedRectangle(cornerRadius: 22))
    }
}
#endif

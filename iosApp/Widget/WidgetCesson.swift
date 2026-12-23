import SwiftUI
import WidgetKit

struct Entree: TimelineEntry {
    let date: Date
    let contenu: ContenuWidget?
}

struct Fournisseur: TimelineProvider {
    func placeholder(in context: Context) -> Entree { Entree(date: .now, contenu: .exemple) }

    func getSnapshot(in context: Context, completion: @escaping (Entree) -> Void) {
        completion(context.isPreview ? placeholder(in: context) : entrees().first!)
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Entree>) -> Void) {
        // L'app relance le widget dès qu'elle a du neuf ; sinon, il se relit une fois ses heures préparées épuisées.
        completion(Timeline(entries: entrees(), policy: .atEnd))
    }

    /// L'entrée en cours et les suivantes. Préparées il y a plus d'un jour : plutôt rien qu'une météo fausse.
    private func entrees() -> [Entree] {
        let toutes = ContenuWidget.lire().map { Entree(date: Date(timeIntervalSince1970: TimeInterval($0.date)), contenu: $0) }
        let enCours = toutes.lastIndex { $0.date <= .now } ?? 0
        guard let derniere = toutes.last, derniere.date.addingTimeInterval(3600) > .now else { return [Entree(date: .now, contenu: nil)] }
        return Array(toutes[enCours...]) + [Entree(date: derniere.date.addingTimeInterval(3600), contenu: nil)]
    }
}

struct VueWidget: View {
    @Environment(\.widgetFamily) private var format
    let entree: Entree

    var body: some View {
        if #available(iOS 17.0, *) {
            contenu.containerBackground(Color("FondWidget"), for: .widget)
        } else {
            contenu.padding().frame(maxWidth: .infinity, maxHeight: .infinity).background(Color("FondWidget"))
        }
    }

    @ViewBuilder private var contenu: some View {
        if let c = entree.contenu {
            if format == .systemSmall { WidgetPetit(contenu: c) } else { WidgetMoyen(contenu: c) }
        } else {
            Text("Ouvrez Cesson'App pour actualiser le widget.").font(.footnote)
        }
    }
}

@main
struct WidgetCesson: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "cesson", provider: Fournisseur()) { VueWidget(entree: $0) }
            .configurationDisplayName("Cesson'App")
            .description("Météo du jour, vigilances et alertes, soleil, puis bus, train et collecte.")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}

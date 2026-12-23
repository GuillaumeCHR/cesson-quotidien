import Foundation

/// Ce que l'app prépare pour le widget (android/shared, WidgetIos.kt). Aucune logique ici : tout est décidé dans l'app.
struct ContenuWidget: Codable {
    struct Meteo: Codable {
        let icone, libelle: String
        let temperature, min, max: Int
        let vent: Int?
    }

    struct Tuile: Codable {
        let picto, titre, detail: String
        let fond: Int
        let glypheClair: Bool
    }

    let date: Int
    let meteo: Meteo?
    /// Toutes les alertes en cours, de la plus à la moins importante.
    let alertes: [Tuile]
    /// Les tuiles du format moyen, et le nombre d'alertes qui n'y tiennent pas.
    let tuiles: [Tuile]
    let cachees: Int
    let lever, coucher, source: String?

    static let groupe = "group.com.yogistudio.cesson"

    /// Vide tant que l'app n'a pas été ouverte une première fois.
    static func lire() -> [ContenuWidget] {
        guard let dossier = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: groupe),
              let octets = try? Data(contentsOf: dossier.appendingPathComponent("widget.json"))
        else { return [] }
        return (try? JSONDecoder().decode([ContenuWidget].self, from: octets)) ?? []
    }

    /// Galerie de widgets d'iOS, et captures.
    static let exemple = ContenuWidget(
        date: 0,
        meteo: Meteo(icone: "meteo_soleil_nuage", libelle: "Éclaircies", temperature: 9, min: 6, max: 11, vent: 20),
        alertes: [Tuile(picto: "alerte_vent", titre: "Vent violent", detail: "Vigilance orange", fond: 0xFFF2994A, glypheClair: false)],
        tuiles: [
            Tuile(picto: "alerte_vent", titre: "Vent violent", detail: "Vigilance orange", fond: 0xFFF2994A, glypheClair: false),
            Tuile(picto: "alerte_metro", titre: "b → Saint-Jacques", detail: "8h12, 8h17", fond: 0xFF1F5F8B, glypheClair: true),
            Tuile(picto: "alerte_train", titre: "Train → Rennes", detail: "8h24", fond: 0xFF1F5F8B, glypheClair: true),
            Tuile(picto: "alerte_collecte", titre: "Bac gris", detail: "Demain", fond: 0xFF2F6B4F, glypheClair: true),
        ],
        cachees: 0, lever: "8h54", coucher: "17h16", source: "Source : Météo-France"
    )
}

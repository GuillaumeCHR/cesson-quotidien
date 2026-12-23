import SwiftUI

// Dessin du widget, repris du grand format Android : la météo et le soleil en tête, puis les tuiles.

private extension Color {
    init(argb: Int) {
        self.init(red: Double(argb >> 16 & 0xFF) / 255, green: Double(argb >> 8 & 0xFF) / 255, blue: Double(argb & 0xFF) / 255)
    }
}

struct WidgetMoyen: View {
    let contenu: ContenuWidget

    /// Les tuiles par deux ; nil : l'invitation à ouvrir l'app, quand des alertes n'ont pas trouvé de place.
    private var rangees: [[ContenuWidget.Tuile?]] {
        let cases: [ContenuWidget.Tuile?] = contenu.tuiles + (contenu.cachees > 0 ? [nil] : [])
        return stride(from: 0, to: cases.count, by: 2).map { Array(cases[$0 ..< Swift.min($0 + 2, cases.count)]) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 8) {
                Temps(meteo: contenu.meteo)
                Spacer(minLength: 4)
                if let m = contenu.meteo { Text(m.libelle).font(.footnote).lineLimit(2).multilineTextAlignment(.trailing) }
                Soleil(contenu: contenu)
            }
            Divider()
            ForEach(rangees.indices, id: \.self) { i in
                HStack(spacing: 10) {
                    ForEach(rangees[i].indices, id: \.self) { j in
                        Group {
                            if let t = rangees[i][j] { TuileVue(tuile: t) } else { Invitation(nombre: contenu.cachees) }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    if rangees[i].count == 1 { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                }
                .frame(maxHeight: .infinity)
            }
            Mention(source: contenu.source)
        }
    }
}

struct WidgetPetit: View {
    let contenu: ContenuWidget

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Temps(meteo: contenu.meteo)
            Spacer(minLength: 0)
            if let a = contenu.alertes.first {
                TuileVue(tuile: a)
                if contenu.alertes.count > 1 { Invitation(nombre: contenu.alertes.count - 1) }
            } else {
                if let m = contenu.meteo { Text(m.libelle).font(.footnote).lineLimit(2) }
                Soleil(contenu: contenu)
            }
            Mention(source: contenu.source)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }
}

/// Icône et vent, température, maximum et minimum.
private struct Temps: View {
    let meteo: ContenuWidget.Meteo?

    var body: some View {
        if let m = meteo {
            HStack(spacing: 8) {
                VStack(spacing: 0) {
                    Image(m.icone).resizable().scaledToFit().frame(width: 30, height: 30).accessibilityLabel(m.libelle)
                    if let v = m.vent {
                        Text("\(v) km/h").font(.system(size: 10)).foregroundStyle(.secondary)
                            .accessibilityLabel("Vent : \(v) kilomètres par heure")
                    }
                }
                Text("\(m.temperature)°").font(.system(size: 28, weight: .medium))
                VStack(alignment: .leading, spacing: 0) {
                    Text("\(m.max)°").font(.footnote.bold())
                    Text("\(m.min)°").font(.footnote).foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Maximum \(m.max) degrés, minimum \(m.min) degrés")
            }
            .lineLimit(1).fixedSize()
        } else {
            Text("Ouvrez Cesson'App pour charger la météo.").font(.footnote)
        }
    }
}

private struct Soleil: View {
    let contenu: ContenuWidget

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            if let h = contenu.lever { ligne("soleil_lever", "Lever du soleil", h) }
            if let h = contenu.coucher { ligne("soleil_coucher", "Coucher du soleil", h) }
        }
        .fixedSize()
    }

    private func ligne(_ icone: String, _ nom: String, _ heure: String) -> some View {
        HStack(spacing: 4) {
            Image(icone).resizable().scaledToFit().frame(width: 16, height: 16).accessibilityLabel(nom)
            Text(heure).font(.footnote)
        }
    }
}

/// Le pictogramme sur sa couleur et deux lignes : le niveau est toujours écrit, jamais dit par la couleur seule.
private struct TuileVue: View {
    let tuile: ContenuWidget.Tuile

    var body: some View {
        HStack(spacing: 7) {
            Image(tuile.picto).resizable().scaledToFit().padding(5)
                .foregroundStyle(tuile.glypheClair ? Color.white : Color(argb: 0x2B1F08))
                .frame(width: 28, height: 28)
                .background(Color(argb: tuile.fond), in: RoundedRectangle(cornerRadius: 8))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(tuile.titre).font(.caption.bold())
                Text(tuile.detail).font(.caption2).foregroundStyle(.secondary)
            }
            .lineLimit(1)
        }
        .accessibilityElement(children: .combine)
    }
}

private struct Invitation: View {
    let nombre: Int
    var body: some View { Text("+\(nombre) dans l'app ›").font(.caption.bold()).foregroundStyle(.tint) }
}

/// La licence de Météo-France demande sa mention quand une de ses vigilances est affichée.
private struct Mention: View {
    let source: String?
    var body: some View {
        if let s = source { Text(s).font(.system(size: 8)).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.7) }
    }
}

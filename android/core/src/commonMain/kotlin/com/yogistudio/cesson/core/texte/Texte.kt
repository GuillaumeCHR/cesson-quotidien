package com.yogistudio.cesson.core.texte

import androidx.compose.ui.platform.UriHandler
import kotlin.math.abs

/*
 * Mise en forme de texte en code commun : ce que l'app faisait avec String.format, java.text.Normalizer et
 * java.net.URLEncoder, avec exactement le même résultat (TexteTest le compare à Java).
 */

/**
 * [x] avec [n] chiffres après la virgule, à la française (« 1,5 ») : String.format(Locale.FRANCE, "%.nf", x).
 * Comme Java, l'arrondi part de l'écriture décimale la plus courte du nombre et monte au demi (2,675 → 2,68).
 */
fun decimales(x: Double, n: Int): String {
    if (x.isNaN()) return "NaN"
    if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
    val negatif = x < 0 || (x == 0.0 && 1.0 / x < 0)
    val (entier, fraction) = arrondir(abs(x), n)
    return (if (negatif) "-" else "") + entier + (if (n > 0) ",$fraction" else "")
}

/** Entier avec une espace fine insécable entre les milliers (« 12 345 ») : String.format(Locale.FRANCE, "%,d", n). */
fun milliers(n: Int): String =
    (if (n < 0) "-" else "") + n.toString().removePrefix("-").reversed().chunked(3).joinToString("\u202F").reversed()

/** Entier sur deux chiffres au moins (« 07 ») : "%02d".format(n). */
fun deuxChiffres(n: Int): String = n.toString().padStart(2, '0')

/** Entier sur [largeur] chiffres au moins, complété de zéros : "%0Nd".format(n) pour n ≥ 0. */
fun zeros(n: Int, largeur: Int): String = n.toString().padStart(largeur, '0')

private fun arrondir(x: Double, n: Int): Pair<String, String> {
    val s = x.toString()
    val mantisse = s.substringBefore('E')
    val exposant = if ('E' in s) s.substringAfter('E').toInt() else 0
    val avant = mantisse.substringBefore('.')
    var chiffres = avant + mantisse.substringAfter('.', "")
    var point = avant.length + exposant
    if (point < 0) {
        chiffres = "0".repeat(-point) + chiffres
        point = 0
    }
    if (chiffres.length < point + n + 1) chiffres = chiffres.padEnd(point + n + 1, '0')
    val gardes = chiffres.substring(0, point + n)
    val arrondi = if (chiffres[point + n] >= '5') plusUn(gardes) else gardes
    val p = point + (arrondi.length - gardes.length)
    return arrondi.substring(0, p).trimStart('0').ifEmpty { "0" } to arrondi.substring(p)
}

/** Ajoute 1 à un nombre écrit en chiffres décimaux (« 0999 » → « 1000 », « » → « 1 »). */
private fun plusUn(chiffres: String): String {
    val c = chiffres.toCharArray()
    var i = c.lastIndex
    while (i >= 0) {
        if (c[i] == '9') { c[i] = '0'; i-- } else { c[i] = c[i] + 1; return c.concatToString() }
    }
    return "1" + c.concatToString()
}

/**
 * [s] sans accents ni autres signes diacritiques (« Pôle » → « Pole ») : java.text.Normalizer en NFD, signes
 * retirés. Couvre les lettres latines (dont le vietnamien) ; œ et æ restent tels quels, comme avec Java.
 */
fun sansAccents(s: String): String = buildString(s.length) {
    for (c in s) {
        if (c in '̀'..'ͯ') continue // signes combinants déjà séparés
        val i = AVEC.indexOf(c)
        append(if (i >= 0) SANS[i] else c)
    }
}

/** Encodage d'un paramètre de formulaire (espace → « + ») : java.net.URLEncoder.encode(s, "UTF-8"). */
fun encoderFormulaire(s: String): String = buildString {
    for (octet in s.encodeToByteArray()) {
        val b = octet.toInt() and 0xFF
        val c = b.toChar()
        when {
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '-' || c == '*' || c == '_' -> append(c)
            c == ' ' -> append('+')
            else -> append('%').append(HEX[b shr 4]).append(HEX[b and 0xF])
        }
    }
}

private const val HEX = "0123456789ABCDEF"

/** Ouvre [uri] (lien, « geo: », « tel: »…) ; faux si aucune app ne sait l'ouvrir, au lieu de planter. */
fun UriHandler.ouvrirSansErreur(uri: String): Boolean = try {
    openUri(uri)
    true
} catch (_: Exception) {
    false
}

/** Verrou pour le code partagé entre fils d'exécution (synchronized sur la JVM). */
expect class Verrou() {
    fun <T> avec(bloc: () -> T): T
}

// Lettres latines accentuées (U+00C0–U+024F, U+1E00–U+1EFF) et leur lettre de base, tirées de la décomposition NFD.
private const val AVEC =
        "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆ" +
        "ćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĨĩĪīĬĭĮįİĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐő" +
        "ŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽžƠơƯưǍǎǏǐǑǒǓǔǕǖǗǘǙǚǛ" +
        "ǜǞǟǠǡǢǣǦǧǨǩǪǫǬǭǮǯǰǴǵǸǹǺǻǼǽǾǿȀȁȂȃȄȅȆȇȈȉȊȋȌȍȎȏȐȑȒȓȔȕȖȗȘșȚțȞȟȦȧ" +
        "ȨȩȪȫȬȭȮȯȰȱȲȳḀḁḂḃḄḅḆḇḈḉḊḋḌḍḎḏḐḑḒḓḔḕḖḗḘḙḚḛḜḝḞḟḠḡḢḣḤḥḦḧḨḩḪḫḬḭḮḯ" +
        "ḰḱḲḳḴḵḶḷḸḹḺḻḼḽḾḿṀṁṂṃṄṅṆṇṈṉṊṋṌṍṎṏṐṑṒṓṔṕṖṗṘṙṚṛṜṝṞṟṠṡṢṣṤṥṦṧṨṩṪṫ" +
        "ṬṭṮṯṰṱṲṳṴṵṶṷṸṹṺṻṼṽṾṿẀẁẂẃẄẅẆẇẈẉẊẋẌẍẎẏẐẑẒẓẔẕẖẗẘẙẛẠạẢảẤấẦầẨẩẪẫẬ" +
        "ậẮắẰằẲẳẴẵẶặẸẹẺẻẼẽẾếỀềỂểỄễỆệỈỉỊịỌọỎỏỐốỒồỔổỖỗỘộỚớỜờỞởỠỡỢợỤụỦủỨ" +
        "ứỪừỬửỮữỰựỲỳỴỵỶỷỸỹ"
private const val SANS =
        "AAAAAACEEEEIIIINOOOOOUUUUYaaaaaaceeeeiiiinooooouuuuyyAaAaAaC" +
        "cCcCcCcDdEeEeEeEeEeGgGgGgGgHhIiIiIiIiIJjKkLlLlLlNnNnNnOoOoOo" +
        "RrRrRrSsSsSsSsTtTtUuUuUuUuUuUuWwYyYZzZzZzOoUuAaIiOoUuUuUuUuU" +
        "uAaAaÆæGgKkOoOoƷʒjGgNnAaÆæØøAaAaEeEeIiIiOoOoRrRrUuUuSsTtHhAa" +
        "EeOoOoOoOoYyAaBbBbBbCcDdDdDdDdDdEeEeEeEeEeFfGgHhHhHhHhHhIiIi" +
        "KkKkKkLlLlLlLlMmMmMmNnNnNnNnOoOoOoOoPpPpRrRrRrRrSsSsSsSsSsTt" +
        "TtTtTtUuUuUuUuUuVvVvWwWwWwWwWwXxXxYyZzZzZzhtwyſAaAaAaAaAaAaA" +
        "aAaAaAaAaAaEeEeEeEeEeEeEeEeIiIiOoOoOoOoOoOoOoOoOoOoOoOoUuUuU" +
        "uUuUuUuUuYyYyYyYy"

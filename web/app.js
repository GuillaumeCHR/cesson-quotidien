// Cesson'App, version web. Mêmes données que l'app Android : les fichiers JSON publiés par le serveur de l'app,
// et les prochains passages du métro et des bus demandés directement à STAR. Aucun traceur, aucun cookie.
// Le navigateur garde le cache hors connexion du service worker et, dans son stockage local, les choix des cartes
// « Mon trajet » (arrêts et gare) : ils ne quittent jamais l'appareil.

import { STAR_CLE } from "./config.js";
import CARTE from "./carte-cesson.js";
import RENNES from "./carte-rennes.js";
import FETES from "./fetes.js";

const DONNEES = "https://cesson-pi.tail7e6f0d.ts.net/";
const STAR = "https://data.explore.star.fr/api/explore/v2.1/catalog/datasets/";
const POLE_VIASILVA = "Cesson - Viasilva";
const FUSEAU = "Europe/Paris";

// --- Outils ----------------------------------------------------------------------------------------

/** Élément DOM sans innerHTML : les textes viennent de sources externes. */
function el(balise, attributs = {}, ...enfants) {
  const e = document.createElement(balise);
  for (const [k, v] of Object.entries(attributs || {})) {
    if (v == null || v === false) continue;
    if (k === "classe") e.className = v;
    else if (k === "style") e.style.cssText = v; // CSSOM : permis par la CSP, contrairement à l'attribut style
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? "" : v);
  }
  for (const c of enfants.flat(Infinity)) if (c != null && c !== false) e.append(c instanceof Node ? c : String(c));
  return e;
}

/** Lien externe, seulement en http(s). */
function lien(url, texte, classe = null) {
  try {
    const u = new URL(url);
    if (u.protocol !== "https:" && u.protocol !== "http:" && u.protocol !== "tel:") return document.createTextNode(texte);
    return el("a", { href: u.href, classe, rel: "noopener noreferrer", target: u.protocol === "tel:" ? null : "_blank" }, texte);
  } catch { return document.createTextNode(texte); }
}
const tel = (numero, texte = numero, classe = "bouton") => lien(`tel:${numero.replace(/\s/g, "")}`, texte, classe);
const pastille = (texte, ton = "neutre") => el("span", { classe: `pastille p-${ton}` }, texte);

const fmt = (options) => new Intl.DateTimeFormat("fr-FR", { timeZone: FUSEAU, ...options });
const FMT_HEURE = fmt({ hour: "numeric", minute: "2-digit" });
const FMT_JOUR = fmt({ weekday: "long", day: "numeric", month: "long" });
const FMT_JOUR_COURT = fmt({ weekday: "short", day: "numeric", month: "short" });
/** « 8h30 », « 20h00 ». */
const heure = (d) => FMT_HEURE.format(new Date(d)).replace(":", "h");
const jourCalendaire = (iso) => new Date(`${iso}T12:00:00`);
/** Date du jour à Cesson, « 2026-11-17 ». */
const aujourdhui = (decalage = 0) => fmt({ year: "numeric", month: "2-digit", day: "2-digit" })
  .formatToParts(new Date(Date.now() + decalage * 86400000))
  .reduce((a, p) => ({ ...a, [p.type]: p.value }), {});
const isoJour = (decalage = 0) => { const p = aujourdhui(decalage); return `${p.year}-${p.month}-${p.day}`; };
/** Jour à Cesson d'un horodatage, « 2026-11-17 ». */
const jourCesson = (d) => new Date(d).toLocaleDateString("sv-SE", { timeZone: FUSEAU });
/** Train encore à afficher : jusqu'à la fin fixée par le serveur (départ réel d'un train en retard, train suivant
 * pour un supprimé), sinon 2 min après son départ. */
const trainVisible = (x) => (x.visible_jusqu_a ? new Date(x.visible_jusqu_a)
  : new Date(new Date(x.heure_reelle || x.heure_theorique).getTime() + 120000)) > Date.now();
/** Les n prochains trains, plus ceux dont l'horaire prévu est passé (en retard ou supprimés), qui ne prennent pas
 * leur place. [liste] triée par horaire prévu. */
const prochainsEtPasses = (liste, n) => {
  const passe = (x) => new Date(x.heure_theorique) < Date.now();
  return [...liste.filter(passe), ...liste.filter((x) => !passe(x)).slice(0, n)];
};
const majuscule = (s) => s ? s[0].toUpperCase() + s.slice(1) : s;
const sansAccents = (s) => (s || "").normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();
const euros = (n) => n.toLocaleString("fr-FR", { minimumFractionDigits: 3, maximumFractionDigits: 3 }) + " €";

/** « il y a 5 min », « il y a 2 h », « le 15 novembre ». */
function depuis(iso) {
  const min = Math.round((Date.now() - new Date(iso)) / 60000);
  if (min < 1) return "à l'instant";
  if (min < 60) return `il y a ${min} min`;
  if (min < 24 * 60) return `il y a ${Math.round(min / 60)} h`;
  return `le ${fmt({ day: "numeric", month: "long" }).format(new Date(iso))}`;
}
/** « 4 min », « maintenant », puis l'heure au-delà d'une heure. */
function attente(iso) {
  const min = Math.floor((new Date(iso) - Date.now()) / 60000);
  if (min < 1) return "maintenant";
  if (min < 60) return `${min} min`;
  return heure(iso);
}

// --- Données ---------------------------------------------------------------------------------------

const cache = new Map();
/** Un fichier du serveur, avec une nouvelle tentative après une seconde si le réseau échoue. */
async function telecharger(nom) {
  for (let essai = 0; essai < 2; essai++) {
    try {
      const r = await fetch(`${DONNEES}${nom}.json`, { cache: "no-cache" });
      if (r.ok) return await r.json();
      if (r.status === 404) return null;
    } catch { /* réseau ou serveur injoignable : on réessaie */ }
    await new Promise((ok) => setTimeout(ok, 1000));
  }
  return null;
}
/**
 * Fichier d'un module du serveur ; null s'il n'est pas (encore) publié ou injoignable. Un échec n'est pas gardé
 * en mémoire : le prochain affichage d'un onglet réessaie.
 */
function module(nom) {
  if (!cache.has(nom)) {
    const p = telecharger(nom);
    cache.set(nom, p);
    p.then((f) => { if (f == null && cache.get(nom) === p) cache.delete(nom); });
  }
  return cache.get(nom);
}

/**
 * Jeu temps réel STAR filtré sur un arrêt ou un parc ; lève une erreur lisible si STAR refuse. Avec la clé, les appels
 * comptent sur le quota du compte ; clé refusée ou quota épuisé : nouvelle tentative anonyme, comme dans l'app.
 */
async function star(jeu, where) {
  const url = `${STAR}${jeu}/records?` + new URLSearchParams({ where, order_by: jeu.includes("passages") ? "depart" : "idparc", limit: "100" });
  let r = await fetch(url, { cache: "no-store", headers: STAR_CLE ? { Authorization: `Apikey ${STAR_CLE}` } : {} });
  if (STAR_CLE && [401, 403, 429].includes(r.status)) r = await fetch(url, { cache: "no-store" });
  if (r.status === 429) throw new Error("Le service temps réel de STAR est saturé en ce moment. Réessayez dans quelques minutes.");
  if (!r.ok) throw new Error(`STAR a répondu ${r.status}.`);
  return (await r.json()).results || [];
}

// --- Cartes ----------------------------------------------------------------------------------------

/** Carte commune : titre, contenu, puis la ligne de fraîcheur (« Mis à jour il y a 12 min · source »). */
function carte(titre, contenu, fichier = null, { classe = "", source = null } = {}) {
  const pied = [];
  if (fichier?.meta) {
    const m = fichier.meta;
    const perime = m.etat !== "ok" || new Date(m.valide_jusqu_a) < new Date();
    pied.push(el("p", { classe: "fraicheur" },
      perime ? el("span", { classe: "ancienne" }, "Données anciennes") : null, perime ? el("br") : null,
      `Mis à jour ${depuis(m.recupere_le)} · ${m.source}`));
  } else if (source) {
    pied.push(el("p", { classe: "fraicheur" }, source));
  }
  // Pages du menu (larges, sans fichier de données) et bandeaux : jamais repliés.
  if (classe.includes("bandeau") || (classe.includes("large") && !fichier)) return el("section", { classe: `carte ${classe}`, "aria-label": titre }, el("h2", {}, titre), contenu, pied);
  // Comme dans l'app : une carte ne dépasse pas HAUTEUR_CARTE ; au-delà, un fondu et « Tout voir » ouvre la carte
  // entière en plein écran. Réévalué quand le contenu change (un <details> ouvert, des données arrivées).
  const corps = el("div", { classe: "corps" }, contenu);
  const bouton = el("button", { type: "button", classe: "tout-voir", hidden: true, onclick: () => pleinEcran(titre, corps, pied) }, "Tout voir →");
  if ("ResizeObserver" in window) new ResizeObserver(() => {
    if (corps.closest("dialog")) return;
    const deborde = corps.scrollHeight > HAUTEUR_CARTE + 48;  // pas pour quelques lignes
    corps.classList.toggle("repliee", deborde);
    bouton.hidden = !deborde;
  }).observe(corps);
  return el("section", { classe: `carte ${classe}`, "aria-label": titre }, el("h2", {}, titre), corps, bouton, pied);
}

/** Hauteur maximale du contenu d'une carte (px CSS) : avec le titre et la ligne de fraîcheur, environ 560. */
const HAUTEUR_CARTE = 440;

/** La carte entière en plein écran (élément <dialog>) : son contenu y est déplacé, puis rendu à la carte à la fermeture. */
function pleinEcran(titre, corps, pied) {
  const enfants = [...corps.childNodes];
  const fermer = el("button", { type: "button", classe: "bouton-icone", "aria-label": "Retour", onclick: () => d.close() }, "←");
  const d = el("dialog", { classe: "plein-ecran", "aria-label": titre },
    el("header", {}, fermer, el("h2", {}, titre)),
    el("div", { classe: "plein-ecran-corps" }, ...enfants, ...pied.map((n) => n.cloneNode(true))));
  d.addEventListener("close", () => { corps.replaceChildren(...enfants); d.remove(); });
  document.body.append(d);
  d.showModal();
  fermer.focus();
}
const absent = (titre, texte = "Données pas encore reçues.") => carte(titre, el("p", { classe: "vide" }, texte));

/** Petite rangée de puces exclusives (jours, carburants…) ; rend le contenu choisi dans [cible]. */
function puces(choix, initial, rendu) {
  const cible = el("div");
  const rangee = el("div", { classe: "puces", role: "group" });
  const choisir = (cle) => {
    for (const b of rangee.children) b.setAttribute("aria-pressed", String(b.dataset.cle === cle));
    cible.replaceChildren(rendu(cle));
  };
  for (const [cle, libelle] of choix) rangee.append(el("button", { type: "button", "data-cle": cle, onclick: () => choisir(cle) }, libelle));
  choisir(initial);
  return el("div", {}, rangee, cible);
}

// Ouverture d'un lieu à partir des jours publiés (plages déjà calculées par le serveur, jours fériés compris).
function ouverture(jours) {
  const maintenant = new Date();
  for (const j of jours || []) {
    if (!j.connu) continue;
    for (const p of j.plages) {
      const debut = new Date(p.debut), fin = new Date(p.fin);
      if (debut <= maintenant && maintenant < fin) return { ouvert: true, jusqua: fin };
    }
  }
  const prochaine = (jours || []).filter((j) => j.connu).flatMap((j) => j.plages).map((p) => new Date(p.debut))
    .filter((d) => d > maintenant).sort((a, b) => a - b)[0];
  const connu = (jours || []).some((j) => j.connu);
  return { ouvert: false, prochaine, connu };
}
function etiquetteOuverture(o) {
  if (o.ouvert) return [pastille("Ouvert", "ouvert"), ` jusqu'à ${heure(o.jusqua)}`];
  if (!o.connu) return [pastille("Horaires inconnus", "neutre")];
  if (!o.prochaine) return [pastille("Fermé", "ferme")];
  const meme = isoJour() === o.prochaine.toLocaleDateString("sv-SE", { timeZone: FUSEAU });
  const demain = isoJour(1) === o.prochaine.toLocaleDateString("sv-SE", { timeZone: FUSEAU });
  const quand = meme ? `à ${heure(o.prochaine)}` : demain ? `demain à ${heure(o.prochaine)}`
    : `${fmt({ weekday: "long" }).format(o.prochaine)} à ${heure(o.prochaine)}`;
  return [pastille("Fermé", "ferme"), ` · ouvre ${quand}`];
}

// --- Éphéméride : calculée dans le navigateur (Astronomy Engine, MIT, chargé par index.html), sans réseau -------
// Comme CarteEphemeride (android/environnement/…/Ephemeride.kt).

const CESSON = { lat: 48.1213, lon: -1.6036, alt: 30 };
/** Décalage de l'heure de Paris sur UTC à l'instant t (ms). */
function decalageParis(t) {
  const p = fmt({ year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23" })
    .formatToParts(new Date(t)).reduce((a, x) => ({ ...a, [x.type]: +x.value }), {});
  return Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute, p.second) - Math.floor(t / 1000) * 1000;
}
/** Minuit à Cesson du jour « 2026-12-05 », en ms. */
function minuitParis(iso) {
  const [a, m, j] = iso.split("-").map(Number);
  const guess = Date.UTC(a, m - 1, j);
  return guess - decalageParis(guess - decalageParis(guess));
}
/** Dimanche de Pâques (Meeus/Jones/Butcher), « 2027-03-28 ». */
function paques(an) {
  const a = an % 19, b = Math.floor(an / 100), c = an % 100, d = Math.floor(b / 4), e = b % 4, f = Math.floor((b + 8) / 25);
  const g = Math.floor((b - f + 1) / 3), h = (19 * a + b - d - g + 15) % 30, i = Math.floor(c / 4), k = c % 4;
  const l = (32 + 2 * e + 2 * i - h - k) % 7, m = Math.floor((a + 11 * h + 22 * l) / 451), n = h + l - 7 * m + 114;
  return `${an}-${String(Math.floor(n / 31)).padStart(2, "0")}-${String(n % 31 + 1).padStart(2, "0")}`;
}
const joursemaine = (iso) => new Date(`${iso}T12:00:00Z`).getUTCDay();
function fetesMobiles(iso) {
  const an = +iso.slice(0, 4), p = paques(an), pentecote = decaler(p, 49);
  let dernierMai = `${an}-05-31`;
  dernierMai = decaler(dernierMai, -joursemaine(dernierMai));
  const meres = dernierMai === pentecote ? decaler(dernierMai, 7) : dernierMai;
  const premierJuin = `${an}-06-01`;
  const peres = decaler(premierJuin, (7 - joursemaine(premierJuin)) % 7 + 14);
  return [[decaler(p, -47), "Mardi gras"], [decaler(p, -46), "Mercredi des Cendres"], [p, "Pâques"], [decaler(p, 1), "Lundi de Pâques"],
    [decaler(p, 39), "Ascension"], [pentecote, "Pentecôte"], [decaler(pentecote, 1), "Lundi de Pentecôte"],
    [meres, "Fête des mères"], [peres, "Fête des pères"]].filter(([j]) => j === iso).map(([, n]) => n);
}
const souhait = (p) => p.length === 0 ? null : `Bonne fête aux ${p.length > 1 ? p.slice(0, -1).join(", aux ") + " et aux " : ""}${p.at(-1)}`;
const PHASES = ["Nouvelle lune", "Premier quartier", "Pleine lune", "Dernier quartier"];

function ephemeride(iso) {
  const A = globalThis.Astronomy;
  const obs = new A.Observer(CESSON.lat, CESSON.lon, CESSON.alt);
  const debut = minuitParis(iso), fin = minuitParis(decaler(iso, 1)), veille = minuitParis(decaler(iso, -1));
  const leveCouche = (corps, dir, de, a) => { const t = A.SearchRiseSet(corps, obs, dir, new Date(de), 1); return t && t.date < a ? t.date : null; };
  const lever = leveCouche(A.Body.Sun, +1, debut, fin), coucher = leveCouche(A.Body.Sun, -1, debut, fin);
  const leverV = leveCouche(A.Body.Sun, +1, veille, debut), coucherV = leveCouche(A.Body.Sun, -1, veille, debut);
  const duree = lever && coucher ? coucher - lever : null;
  const ecart = duree != null && leverV && coucherV ? duree - (coucherV - leverV) : null;
  let q = A.SearchMoonQuarter(new Date(debut));
  const duJour = q.time.date < fin ? q : null;
  while (q.time.date < fin) q = A.NextMoonQuarter(q);
  const midi = new Date((debut + fin) / 2);
  const angle = A.MoonPhase(midi);
  const phase = duJour ? PHASES[duJour.quarter] : angle < 90 ? "Premier croissant" : angle < 180 ? "Lune gibbeuse croissante"
    : angle < 270 ? "Lune gibbeuse décroissante" : "Dernier croissant";
  const an = +iso.slice(0, 4);
  const saisons = [an, an + 1].flatMap((y) => { const s = A.Seasons(y);
    return [["Équinoxe de printemps", s.mar_equinox], ["Solstice d'été", s.jun_solstice], ["Équinoxe d'automne", s.sep_equinox], ["Solstice d'hiver", s.dec_solstice]]
      .map(([nom, t]) => ({ nom, le: t.date })); });
  let heure_ = null;
  for (let k = 0; k <= 7; k++) {
    const j = decaler(iso, k), a = decalageParis(minuitParis(j)), b = decalageParis(minuitParis(decaler(j, 1)));
    if (a !== b) { heure_ = { jour: j, dans: k, decalage: (b - a) / 3600000 }; break; }
  }
  const [, mm, jj] = iso.split("-").map(Number);
  const fete = FETES[Math.round((Date.UTC(2024, mm - 1, jj) - Date.UTC(2024, 0, 1)) / 86400000)];
  return {
    prenoms: fete[0], evenements: [fete[1], ...fetesMobiles(iso), saisons.find((s) => s.le >= debut && s.le < fin)?.nom].filter(Boolean),
    lever, coucher, duree, ecart,
    lune: { phase, eclairee: Math.round(A.Illumination(A.Body.Moon, midi).phase_fraction * 100),
      lever: leveCouche(A.Body.Moon, +1, debut, fin), coucher: leveCouche(A.Body.Moon, -1, debut, fin),
      prochaine: PHASES[q.quarter], prochaineLe: q.time.date },
    prochaineSaison: saisons.find((s) => s.le >= fin), heure: heure_,
  };
}

function carteEphemeride() {
  const iso = isoJour();
  if (!globalThis.Astronomy) return absent("Éphéméride", "Calcul indisponible dans ce navigateur.");
  const e = ephemeride(iso);
  const quand = (d) => { const j = jourCesson(d); return `${j === iso ? "aujourd'hui" : j === isoJour(1) ? "demain" : FMT_JOUR.format(d)} à ${heure(d)}`; };
  const hm = (ms) => { const min = Math.round(ms / 60000); return `${Math.floor(min / 60)} h ${String(min % 60).padStart(2, "0")}`; };
  const ecart = (ms) => { const m = Math.round(ms / 60000); return m > 0 ? `+${m} min` : m < 0 ? `−${-m} min` : "stable"; };
  const debutAn = Date.UTC(+iso.slice(0, 4), 0, 1), jourAn = Math.round((Date.UTC(...iso.split("-").map((x, i) => i === 1 ? x - 1 : +x)) - debutAn) / 86400000) + 1;
  const h = e.heure;
  const nomJour = (j) => fmt({ weekday: "long" }).format(jourCalendaire(j));
  const lune = e.lune;
  const luneHeures = [lune.lever && `lever ${heure(lune.lever)}`, lune.coucher && `coucher ${heure(lune.coucher)}`].filter(Boolean).join(", ");
  return carte("Éphéméride", el("div", {},
    el("h3", {}, majuscule(jourLong(iso))),
    e.evenements.length > 0 && el("div", { classe: "pastilles" }, e.evenements.map((x) => pastille(x, "info"))),
    souhait(e.prenoms) && el("p", {}, el("strong", {}, souhait(e.prenoms))),
    e.lever && e.coucher && el("p", {}, `Soleil : lever ${heure(e.lever)}, coucher ${heure(e.coucher)}`, el("br"),
      el("span", { classe: "doux" }, `Durée du jour ${hm(e.duree)}${e.ecart != null ? ` (${ecart(e.ecart)} sur la veille)` : ""}`)),
    el("p", {}, `${lune.phase}, éclairée à ${lune.eclairee} %`, el("br"),
      el("span", { classe: "doux" }, `${lune.prochaine} ${quand(lune.prochaineLe)}${luneHeures ? ` · Lune : ${luneHeures}` : ""}`)),
    h && el("p", {}, el("strong", {}, `Passage à l'heure ${h.decalage > 0 ? "d'été" : "d'hiver"}`), el("br"),
      h.dans === 0 ? `Cette nuit, les horloges ont ${h.decalage > 0 ? "avancé" : "reculé"} d'une heure.`
      : `${h.dans === 1 ? "Cette nuit" : `Dans la nuit de ${jourLong(decaler(h.jour, -1))} à ${nomJour(h.jour)}`}, à ${h.decalage > 0 ? 2 : 3}h il sera ${h.decalage > 0 ? 3 : 2}h.`),
    el("p", { classe: "doux petit" }, `${e.prochaineSaison.nom} ${quand(e.prochaineSaison.le)} · jour ${jourAn} de l'année`)),
  null, { source: "Calculé sur cet appareil (Astronomy Engine) · fêtes du calendrier usuel" });
}

// --- Vigilances (bandeaux en tête d'Aujourd'hui) ---------------------------------------------------

const RANG = { vert: 0, jaune: 1, orange: 2, rouge: 3 };
async function bandeaux() {
  const [crues, meteo, pollution] = await Promise.all([module("vigicrues"), module("vigilance_meteo"), module("episodes_pollution")]);
  const res = [];
  const v = crues?.donnees;
  if (v && RANG[v.vigilance] >= 1) {
    res.push(carte(`Vigilance ${v.vigilance} crues`, el("div", {},
      el("p", {}, `La Vilaine (tronçon ${v.troncon.nom}) est en vigilance ${v.vigilance}.`),
      lien(v.troncon.url || "https://www.vigicrues.gouv.fr/", "Voir sur Vigicrues", "bouton plein")), crues,
    { classe: `bandeau ${v.vigilance} large` }));
  }
  // Un jour par ligne : chaque jour garde sa couleur et ses phénomènes (crues à part, elles ont leur bandeau).
  const jours = (meteo?.donnees?.jours || []).filter((j) => new Date(j.fin) > new Date()).map((j) => {
    const phenomenes = (j.phenomenes || []).filter((p) => p.id !== "4" && RANG[p.couleur] >= 1);
    const niveau = phenomenes.reduce((m, p) => (RANG[p.couleur] > RANG[m] ? p.couleur : m), "vert");
    const quand = jourCesson(j.debut) === isoJour() ? "aujourd'hui" : "demain";
    return { niveau, quand, noms: phenomenes.map((p) => p.nom).join(", ") };
  }).filter((j) => j.niveau !== "vert");
  if (jours.length) {
    const pire = jours.reduce((m, j) => (RANG[j.niveau] > RANG[m] ? j.niveau : m), "vert");
    const [j1, j2] = jours;
    const pareils = j2 && j1.niveau === j2.niveau && j1.noms === j2.noms;
    const lignes = pareils ? [{ ...j1, quand: "aujourd'hui et demain" }] : jours;
    res.push(carte("Vigilance météo", el("div", {},
      ...lignes.map((j) => el("p", {}, pastille(`Vigilance ${j.niveau}`, j.niveau), ` ${j.quand} · ${j.noms}`)),
      el("p", { classe: "petit doux" }, `Source : Météo-France, bulletin du ${fmt({ day: "2-digit", month: "2-digit" }).format(new Date(meteo.donnees.mis_a_jour))} à ${heure(meteo.donnees.mis_a_jour)}.`),
      ...(meteo.donnees.textes || []).slice(0, 1).map((t) => el("p", {}, t.texte)),
      lien("https://vigilance.meteofrance.fr/fr/ille-et-vilaine", "Vigilance Météo-France", "bouton")), null,
    { classe: `bandeau ${pire} large` }));
  }
  const ep = pollution?.donnees;
  const jour = ep?.jours?.find((j) => j.date >= isoJour() && j.etat && j.etat !== "aucun");
  if (jour) {
    res.push(carte("Épisode de pollution", el("p", {},
      `${majuscule(FMT_JOUR.format(jourCalendaire(jour.date)))} : ${{ information: "procédure d'information et de recommandation",
        alerte: "procédure d'alerte", alerte_persistance: "alerte sur persistance" }[jour.etat] || jour.etat} (${ep.zone}).`),
    pollution, { classe: "bandeau orange large" }));
  }
  return res;
}

// --- Aujourd'hui ----------------------------------------------------------------------------------

async function carteMeteo() {
  const f = await module("meteo");
  if (!f) return absent("Météo à Cesson");
  const d = f.donnees, a = d.actuelle;
  const maintenant = Date.now();
  const heures = d.heures.filter((h) => new Date(h.horodatage) > maintenant).filter((_, i) => i % 2 === 0).slice(0, 6);
  const jour = d.jours.find((j) => j.date === isoJour()) || d.jours[0];
  const demain = d.jours.find((j) => j.date === isoJour(1));
  return carte("Météo à Cesson", el("div", {},
    el("div", { classe: "ligne" }, el("span", { classe: "grand" }, `${Math.round(a.temperature)}°`),
      el("div", { classe: "etire" }, el("strong", {}, a.libelle), el("br"), el("span", { classe: "doux" }, `Ressenti ${Math.round(a.ressentie)}°`))),
    jour && el("p", {}, el("strong", {}, "Aujourd'hui "), `${Math.round(jour.min)}° / ${Math.round(jour.max)}° · ${jour.libelle}`,
      jour.precipitation_mm >= 0.1 ? ` · ${jour.precipitation_mm.toLocaleString("fr-FR", { maximumFractionDigits: 1 })} mm` : ""),
    jour?.rafales_max_kmh > 50 && el("p", {}, `Rafales jusqu'à ${Math.round(jour.rafales_max_kmh)} km/h`),
    heures.length > 0 && el("div", { classe: "heures" }, heures.map((h) =>
      el("div", {}, el("span", { classe: "doux" }, heure(h.horodatage).replace(/h00$/, "h")), el("strong", {}, `${Math.round(h.temperature)}°`),
        el("span", { classe: "petit" }, h.libelle)))),
    demain && el("p", {}, el("strong", {}, "Demain "), `${Math.round(demain.min)}° / ${Math.round(demain.max)}° · ${demain.libelle}`),
  ), f);
}

async function carteVilaine() {
  const [f, v] = await Promise.all([module("vilaine"), module("vigicrues")]);
  if (!f) return absent("La Vilaine et les crues");
  const m = f.donnees.mesure;
  const vig = v?.donnees?.vigilance;
  const tendance = { hausse: "En hausse", baisse: "En baisse", stable: "Stable" }[m.tendance] || "";
  return carte("La Vilaine et les crues", el("div", {},
    vig && el("p", {}, pastille(vig === "vert" ? "Pas de vigilance crues" : `Vigilance ${vig}`, vig === "vert" ? "ouvert" : vig),
      el("span", { classe: "doux" }, ` Tronçon ${v.donnees.troncon.nom}`)),
    el("div", { classe: "ligne" }, el("span", { classe: "grand" }, `${(m.valeur / 1000).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} m`),
      el("div", { classe: "etire" }, el("strong", {}, tendance), el("br"),
        el("span", { classe: "doux petit" }, `Mesure à Pont Briand de ${heure(m.horodatage)}`))),
    lien(f.donnees.station.url || "https://www.vigicrues.gouv.fr/", "Voir sur Vigicrues", "bouton"),
  ), f);
}

/** Prochains passages du métro et des bus à l'arrêt [nomarret], 2 par ligne et destination, dans [corps]. */
async function remplirPassages(corps, nomarret, max = Infinity) {
  corps.replaceChildren(el("p", { classe: "doux" }, "Interrogation de STAR…"));
  const nom = nomarret.replace(/"/g, "");
  try {
    const [metro, bus] = await Promise.all([
      star("tco-metro-circulation-passages-tr", `nomarret="${nom}"`),
      star("tco-bus-circulation-passages-tr", `nomarret="${nom}"`)]);
    const departs = [
      ...metro.filter((p) => p.depart).map((p) => ({ ligne: p.nomcourtligne, metro: true, destination: p.destination, heure: p.depart, arret: p.nomarret })),
      ...bus.filter((p) => (p.depart || p.departtheorique) && (!p.visibilite || p.visibilite === "Grand public"))
        .map((p) => ({ ligne: p.nomcourtligne, metro: false, destination: p.destination, heure: p.depart || p.departtheorique, arret: p.nomarret,
          theorique: p.precision !== "Temps réel" })),
    ].filter((d) => sansAccents(d.destination).replace(/[^a-z]/g, "") !== sansAccents(d.arret).replace(/[^a-z]/g, ""))
      .filter((d) => new Date(d.heure) > Date.now() - 30000)
      .sort((a, b) => new Date(a.heure) - new Date(b.heure));
    const groupes = new Map();
    for (const d of departs) {
      const k = `${d.ligne}|${d.destination}`;
      if (!groupes.has(k)) groupes.set(k, []);
      if (groupes.get(k).length < 3) groupes.get(k).push(d);
    }
    const lignes = [...groupes.values()].sort((a, b) => (b[0].metro - a[0].metro) || (new Date(a[0].heure) - new Date(b[0].heure)));
    if (lignes.length === 0) { corps.replaceChildren(el("p", { classe: "vide" }, "Aucun départ annoncé pour l'instant.")); return; }
    const rendre = (nb) => {
      const autres = lignes.length - nb;
      remplacer(corps, el("ul", { classe: "liste" }, lignes.slice(0, nb).map((g) => el("li", { classe: "ligne" },
        el("span", { classe: "ligne-star", style: null, "data-ligne": g[0].ligne }, g[0].ligne),
        el("span", { classe: "etire" }, g[0].destination),
        el("span", { classe: "chiffre" }, attente(g[0].heure)),
        g[1] && el("span", { classe: "doux" }, attente(g[1].heure))))),
        autres > 0 && el("button", { type: "button", classe: "tout-voir", onclick: () => rendre(Infinity) },
          autres === 1 ? "1 autre direction" : `${autres} autres directions`));
      colorerLignes(corps);
    };
    rendre(max);
  } catch (e) {
    corps.replaceChildren(el("p", {}, e.message), lien("https://www.star.fr/", "Horaires sur star.fr", "bouton"));
  }
}

async function carteDeparts() {
  const corps = el("div");
  remplirPassages(corps, POLE_VIASILVA);
  return carte("Métro et bus ViaSilva", corps, null, { source: "STAR (Rennes Métropole, Keolis Rennes), temps réel, ODbL" });
}

// Choix des cartes « Mon trajet » (arrêt, destination, gare), gardés dans le stockage local du navigateur, sur
// l'appareil seulement. Stockage bloqué (navigation privée, données effacées) : les choix durent le temps de la visite.
const CLE_CHOIX = "cessonapp-choix";
function lireChoix() {
  try { return JSON.parse(localStorage.getItem(CLE_CHOIX)) || {}; } catch { return {}; }
}
function enregistrerChoix() {
  try {
    localStorage.setItem(CLE_CHOIX, JSON.stringify({ arret: trajet.arret, destination: trajet.destination, gare: trajetTrain.gare }));
  } catch { /* stockage indisponible : le choix vaut pour la visite */ }
}
const apresMidi = () => parseInt(fmt({ hour: "numeric", hourCycle: "h23" }).format(new Date()), 10) >= 13;
/** Remplace le contenu de [noeud] ; les listes sont aplaties et les valeurs vides ignorées, comme dans el(). */
const remplacer = (noeud, ...enfants) => noeud.replaceChildren(...enfants.flat(Infinity).filter((c) => c != null && c !== false));
const choix = lireChoix();
const texte = (v) => typeof v === "string" && v ? v : null;
// Le sens (aller ou retour) n'est pas gardé : il se choisit selon l'heure à chaque visite, comme dans l'app.
const trajet = { arret: texte(choix.arret), destination: texte(choix.destination), retour: null };
const trajetTrain = { gare: texte(choix.gare), retour: null };

/** Rangée Aller / Retour ; [retour] est l'état actuel, [changer] reçoit le nouveau. */
function allerRetour(retour, changer) {
  return el("div", { classe: "puces", role: "group" },
    el("button", { type: "button", "aria-pressed": String(!retour), onclick: () => changer(false) }, "Aller"),
    el("button", { type: "button", "aria-pressed": String(retour), onclick: () => changer(true) }, "Retour"));
}

/**
 * Mon trajet réseau Star : un arrêt à Cesson et, si l'on veut, une destination sur tout le réseau. Aller : les bus et
 * métros en approche de l'arrêt de Cesson ; retour : ceux en approche de la destination (comme l'app).
 */
async function carteMonTrajet() {
  const f = await module("lignes_star");
  if (!f) return absent("Mon trajet réseau Star");
  const d = f.donnees;
  const corps = el("div");
  // Un choix gardé d'une visite précédente qui n'existe plus dans le réseau est oublié.
  if (trajet.arret && !d.arrets.some((a) => a.nom === trajet.arret)) trajet.arret = null;
  if (trajet.destination && !d.reseau.some((a) => a.nom === trajet.destination)) trajet.destination = null;
  const rendre = () => {
    const retour = trajet.destination && (trajet.retour ?? apresMidi());
    const choixArret = el("select", { id: "trajet-arret", onchange: (e) => { trajet.arret = e.target.value || null; enregistrerChoix(); rendre(); } },
      el("option", { value: "" }, "Choisir un arrêt"),
      [...d.arrets].sort((a, b) => a.nom.localeCompare(b.nom, "fr")).map((a) =>
        el("option", { value: a.nom, selected: a.nom === trajet.arret }, a.nom)));
    const noms = new Set(d.reseau.map((a) => a.nom));
    const choixDestination = el("input", {
      id: "trajet-destination", list: "trajet-reseau", value: trajet.destination || "", placeholder: "Rechercher un arrêt", autocomplete: "off",
      onchange: (e) => {
        const v = e.target.value.trim();
        if (v && !noms.has(v)) { e.target.setCustomValidity("Aucun arrêt du réseau STAR ne porte ce nom."); e.target.reportValidity(); return; }
        e.target.setCustomValidity("");
        trajet.destination = v || null; trajet.retour = null; enregistrerChoix(); rendre();
      },
    });
    const passages = el("div");
    const origine = retour ? trajet.destination : trajet.arret;
    remplacer(corps,
      el("div", { classe: "choix" },
        el("label", { for: "trajet-arret" }, "À Cesson"), choixArret,
        el("label", { for: "trajet-destination" }, "Destination"), choixDestination,
        el("datalist", { id: "trajet-reseau" }, d.reseau.map((a) => el("option", { value: a.nom })))),
      trajet.destination && allerRetour(retour, (v) => { trajet.retour = v; rendre(); }),
      origine ? [el("p", { classe: "doux petit" }, `Départs de ${origine}`), passages]
        : el("p", { classe: "vide" }, "Choisissez votre arrêt à Cesson et, si vous voulez, votre destination n'importe où sur le réseau STAR."),
    );
    if (origine) remplirPassages(passages, origine);
  };
  rendre();
  return carte("Mon trajet réseau Star", corps, null, { source: "STAR (Rennes Métropole, Keolis Rennes), temps réel, ODbL" });
}

/** Comme arretsProches (Star.kt) : distance du quai le plus proche, 5 arrêts au plus, à moins de 2 km. */
const RAYON_PROXIMITE_M = 2000;
function arretsProches(reseau, position) {
  return reseau.filter((a) => a.quais?.length)
    .map((a) => a.quais.map(([lat, lon]) => ({ arret: a, quai: { lat, lon }, m: distance(position, { lat, lon }) }))
      .sort((x, y) => x.m - y.m)[0])
    .filter((a) => a.m <= RAYON_PROXIMITE_M).sort((a, b) => a.m - b.m).slice(0, 5);
}

/**
 * Arrêts à proximité (comme l'app) : rien n'est relevé ni demandé à STAR sans un appui sur « Autour de moi ». Les
 * départs du plus proche s'affichent tout de suite, ceux d'un autre arrêt quand on le touche.
 */
async function carteArretsProches() {
  const f = await module("lignes_star");
  if (!f?.donnees.reseau.some((a) => a.quais?.length) || !navigator.geolocation) return absent("Arrêts à proximité");
  const corps = el("div");
  let position = null, mesure = null, enCours = false, echec = false;
  const localiser = () => {
    enCours = true; echec = false; rendre();
    navigator.geolocation.getCurrentPosition((p) => {
      position = { lat: p.coords.latitude, lon: p.coords.longitude }; mesure = new Date(p.timestamp); enCours = false; rendre();
    }, () => { enCours = false; echec = true; rendre(); }, { maximumAge: 15000, timeout: 15000 });
  };
  const bouton = (nom) => el("button", { type: "button", classe: "bouton", disabled: enCours, onclick: localiser },
    enCours ? "Recherche de votre position…" : nom);
  const erreur = () => echec && el("p", { classe: "petit" }, "Position introuvable : vérifiez que la localisation est activée et autorisée pour ce site.");
  const arret = ({ arret: a, quai, m }, i) => {
    const departs = el("div");
    let demande = false;
    const charger = () => { if (!demande) { demande = true; remplirPassages(departs, a.nom, 3); } };
    if (i === 0) charger();
    return el("details", { classe: "arret-proche", open: i === 0, ontoggle: (e) => { if (e.target.open) charger(); } },
      el("summary", {}, el("span", { classe: "ligne" }, el("strong", {}, a.nom),
        el("span", { classe: "lignes-arret etire doux petit" }, a.lignes.join(" · ")), el("span", { classe: "chiffre" }, formaterDistance(m)))),
      departs,
      // Marche estimée comme dans l'app : 80 m par minute, 30 % de détour. Seul l'arrêt est transmis, pas la position.
      lien(`https://www.google.com/maps/dir/?api=1&travelmode=walking&destination=${quai.lat},${quai.lon}`,
        `Itinéraire à pied, env. ${Math.max(1, Math.ceil(m * 1.3 / 80))} min`));
  };
  function rendre() {
    if (!position) {
      remplacer(corps, bouton("Autour de moi"), erreur(),
        el("p", { classe: "doux petit" }, "Votre position reste sur votre appareil. STAR reçoit seulement le nom de l'arrêt dont vous voyez les départs."));
      return;
    }
    const proches = arretsProches(f.donnees.reseau, position);
    remplacer(corps,
      el("div", { classe: "ligne" }, el("span", { classe: "etire doux petit" }, `Position relevée à ${fmt({ hour: "2-digit", minute: "2-digit" }).format(mesure)}`),
        el("button", { type: "button", classe: "tout-voir", disabled: enCours, onclick: localiser }, enCours ? "Recherche…" : "Actualiser")), erreur(),
      proches.length ? proches.map(arret) : el("p", { classe: "vide" }, "Aucun arrêt STAR à moins de 2 km."));
    colorerLignes(corps);
  }
  rendre();
  return carte("Arrêts à proximité", corps, null, { source: "STAR (Rennes Métropole, Keolis Rennes), temps réel, ODbL" });
}

/** Couleurs officielles des lignes (module lignes_star) : tout le réseau, à défaut celles de Cesson. */
async function colorerLignes(racine) {
  const f = await module("lignes_star");
  const lignes = new Map([...(f?.donnees?.lignes || []).map((l) => [l.nom_court, { fond: l.couleur, texte: l.couleur_texte }]),
    ...Object.entries(f?.donnees?.couleurs || {})]);
  for (const s of racine.querySelectorAll(".ligne-star")) {
    const l = lignes.get(s.dataset.ligne);
    if (l) { s.style.background = l.fond; s.style.color = l.texte; }
  }
}

const SVG = "http://www.w3.org/2000/svg";
function svg(balise, attributs = {}, ...enfants) {
  const e = document.createElementNS(SVG, balise);
  for (const [k, v] of Object.entries(attributs)) e.setAttribute(k, v);
  for (const c of enfants.flat()) if (c) e.append(c);
  return e;
}

/** Plan de la circulation : limite de Cesson, Vilaine, et chaque tronçon dans la couleur de son état (comme l'app). */
function planCirculation(troncons, compact = false) {
  // Compact (accueil) : plus petit, et seulement les tronçons mesurés.
  if (compact) troncons = troncons.filter((t) => t.etat !== "inconnu");
  const { cos_lat0: k, x0, y0, etendue } = CARTE.projection;
  const E = 1000; // coordonnées de la carte (0 à 1) mises à l'échelle du viewBox
  const ligne = (pts) => pts.map(([x, y]) => `${(x * E).toFixed(1)},${(y * E).toFixed(1)}`).join(" ");
  const projete = (pts) => pts.map(([lon, lat]) => [(lon * k - x0) / etendue, (y0 - lat) / etendue]);
  const n = {};
  for (const t of troncons) n[t.etat] = (n[t.etat] || 0) + 1;
  const resume = [["bloque", "bloqués"], ["sature", "saturés"], ["dense", "denses"], ["fluide", "fluides"]]
    .filter(([e]) => n[e]).map(([e, mot]) => `${n[e]} ${mot}`).join(", ") || "aucun tronçon mesuré";
  const marge = 10;
  const plan = svg("svg", {
    class: `plan-circulation${compact ? " compact" : ""}`, role: "img", "aria-label": `Plan de la circulation à Cesson-Sévigné : ${resume}. Le détail suit en texte.`,
    viewBox: `${-marge} ${-marge} ${CARTE.largeur * E + 2 * marge} ${CARTE.hauteur * E + 2 * marge}`,
  },
    svg("polygon", { class: "plan-commune", points: ligne(CARTE.contour) }),
    CARTE.vilaine.map((m) => svg("polyline", { class: "plan-vilaine", points: ligne(m) })),
    troncons.filter((t) => t.points?.length > 1)
      .map((t) => svg("polyline", { class: `plan-trafic ${t.etat}${t.rocade ? " rocade" : ""}`, points: ligne(projete(t.points)) })),
  );
  return el("figure", { classe: "plan" }, plan);
}

/**
 * Plan de Rennes et de sa première couronne (comme l'app) : limites des communes, Cesson teintée et cernée, Vilaine et
 * Ille, puis la rocade entière, les voies rapides (épaisses), les grands axes, les boulevards de Rennes et les rues de
 * Cesson dans la couleur de leur état.
 */
function planMetropole(troncons, compact = false) {
  if (compact) troncons = troncons.filter((t) => t.etat !== "inconnu");
  const { cos_lat0: k, x0, y0, etendue } = RENNES.projection;
  const E = 1000;
  const ligne = (pts) => pts.map(([x, y]) => `${(x * E).toFixed(1)},${(y * E).toFixed(1)}`).join(" ");
  const projete = (pts) => pts.map(([lon, lat]) => [(lon * k - x0) / etendue, (y0 - lat) / etendue]);
  const n = {};
  for (const t of troncons) n[t.etat] = (n[t.etat] || 0) + 1;
  const resume = [["bloque", "bloqués"], ["sature", "saturés"], ["dense", "denses"], ["fluide", "fluides"]]
    .filter(([e]) => n[e]).map(([e, mot]) => `${n[e]} ${mot}`).join(", ") || "aucun tronçon mesuré";
  const classe = (c) => c.insee === RENNES.insee_cesson ? "plan-cesson" : c.insee === RENNES.insee_rennes ? "plan-rennes" : "plan-voisine";
  const plan = svg("svg", {
    class: `plan-circulation metropole${compact ? " compact" : ""}`, role: "img",
    "aria-label": `Plan de la circulation à Rennes et autour, Cesson-Sévigné mise en évidence : ${resume}. Le détail suit en texte.`,
    viewBox: `0 0 ${RENNES.largeur * E} ${RENNES.hauteur * E}`, preserveAspectRatio: "xMidYMid meet",
  },
    RENNES.communes.map((c) => svg("polygon", { class: classe(c), points: ligne(c.contour) })),
    RENNES.rivieres.map((m) => svg("polyline", { class: "plan-vilaine riviere", points: ligne(m) })),
    troncons.filter((t) => t.points?.length > 1)
      .map((t) => svg("polyline", { class: `plan-trafic ${t.etat}${t.rocade ? " rocade" : ""}`, points: ligne(projete(t.points)) })),
  );
  return el("figure", { classe: "plan" }, plan);
}

/** [complet] : tous les axes de Cesson ; sinon, seulement ceux qui ne sont pas fluides (accueil). */
async function carteCirculation(complet = true) {
  const f = await module("circulation");
  if (!f) return absent("Circulation");
  const d = f.donnees;
  const axes = complet ? d.axes_cesson : d.axes_cesson.filter((a) => a.etat !== "fluide" && a.etat !== "inconnu");
  const ton = (e) => ({ fluide: "ouvert", dense: "jaune", sature: "orange", bloque: "rouge" }[e] || "neutre");
  const nom = (e) => ({ fluide: "Fluide", dense: "Dense", sature: "Saturé", bloque: "Bloqué", inconnu: "Inconnu" }[e] || majuscule(e));
  return carte("Circulation", el("div", {},
    d.troncons_metropole?.length > 0 ? planMetropole(d.troncons_metropole, !complet)
      : d.troncons?.length > 0 && planCirculation(d.troncons, !complet),
    el("h3", {}, "Rocade est"),
    el("ul", { classe: "liste" }, d.rocade_est.map((r) => el("li", { classe: "ligne" },
      el("span", { classe: "etire" }, r.libelle, ...(r.ralentissements || []).map((x) => el("div", { classe: "doux petit" }, `${nom(x.etat)} entre ${x.entre}`))),
      pastille(nom(r.etat), ton(r.etat)), r.vitesse != null && el("span", { classe: "chiffre" }, `${r.vitesse} km/h`)))),
    el("h3", {}, "Dans Cesson"),
    !complet && axes.length === 0 && el("p", {}, pastille("Fluide", "ouvert"), " Pas de ralentissement sur les grands axes."),
    el("ul", { classe: "liste" }, axes.map((a) => el("li", { classe: "ligne" },
      el("span", { classe: "etire" }, a.nom), pastille(nom(a.etat), ton(a.etat))))),
    el("p", { classe: "doux petit" }, `Mesure de ${heure(d.mesure_le)}.`),
  ), f);
}

const nomJour = (iso) => iso === isoJour() ? "Aujourd'hui" : iso === isoJour(1) ? "Demain" : majuscule(fmt({ weekday: "long" }).format(jourCalendaire(iso)));
const SOURCE_ATMO = "Source : Atmo France / AASQA (Air Breizh)";

/** Qualité de l'air : indice ATMO du jour (et du lendemain une fois publié), polluant en cause. */
async function carteAir() {
  const f = await module("qualite_air");
  if (!f) return absent("Qualité de l'air", "Indice ATMO pas encore reçu. Air Breizh le publie chaque jour vers 16h.");
  const d = f.donnees;
  const jours = d.jours.filter((j) => j.date >= isoJour());
  const cause = (j) => (j.responsables || []).map((p) => j.sous_indices?.find((x) => x.polluant === p)?.nom || p).join(", ");
  return carte("Qualité de l'air", el("div", {},
    jours.length === 0 ? el("p", { classe: "vide" }, "Pas d'indice pour aujourd'hui : Air Breizh ne l'a pas encore publié.") :
      el("ul", { classe: "liste" }, jours.map((j) => el("li", { classe: "ligne" },
        el("span", { classe: "etire" }, el("strong", {}, nomJour(j.date)), el("br"),
          el("span", { classe: "doux petit" }, cause(j) ? `Dû à ${cause(j)}` : "Indice ATMO")),
        el("span", { classe: "pastille", style: `background:${/^#[0-9a-f]{6}$/i.test(j.couleur) ? j.couleur : "#888"};color:#14211C` }, j.libelle)))),
    el("p", { classe: "doux petit" }, `Indice calculé pour ${d.zone}, qui vaut pour Cesson.`),
    lien("https://www.airbreizh.asso.fr/", "Conseils et cartes sur Air Breizh", "bouton"),
    el("p", { classe: "doux petit" }, SOURCE_ATMO)), f);
}

/** Indice pollen de Cesson : aujourd'hui et les jours suivants, espèces en cause. */
async function cartePollens() {
  const f = await module("pollens");
  if (!f) return absent("Indice pollen", "Indice pollen pas encore reçu. Air Breizh le publie chaque jour vers 16h.");
  const d = f.donnees;
  const jours = d.jours.filter((j) => j.date >= isoJour());
  const j = jours[0];
  const especes = (x) => (x.especes || []).filter((e) => e.code >= 3).sort((a, b) => b.code - a.code).map((e) => e.nom);
  return carte("Indice pollen", el("div", {},
    !j ? el("p", { classe: "vide" }, "Pas d'indice pour aujourd'hui : Air Breizh ne l'a pas encore publié.") : [
      j.alerte && el("p", {}, pastille("Alerte pollens d'Air Breizh", "orange")),
      el("ul", { classe: "liste" }, jours.map((x) => el("li", { classe: "ligne" },
        el("span", { classe: "etire" }, el("strong", {}, nomJour(x.date)),
          especes(x).length > 0 && [el("br"), el("span", { classe: "doux petit" }, `Surtout ${especes(x).join(", ")}`)]),
        pastille(x.libelle, x.alerte ? "orange" : x.code >= 3 ? "jaune" : "neutre")))),
    ],
    el("p", { classe: "doux petit" }, `Indice calculé pour ${d.commune}.`),
    el("p", { classe: "doux petit" }, SOURCE_ATMO)), f);
}

/** Épisodes de pollution : procédures préfectorales d'aujourd'hui et de demain. */
async function carteEpisodes() {
  const f = await module("episodes_pollution");
  if (!f) return absent("Épisodes de pollution");
  const d = f.donnees;
  const ETATS = { information: ["Information et recommandation", "jaune"], alerte: ["Alerte", "orange"], alerte_persistance: ["Alerte sur persistance", "rouge"] };
  const aVenir = d.jours.filter((j) => j.date >= isoJour() && j.date <= isoJour(1) && j.etat && j.etat !== "aucun");
  return carte("Épisodes de pollution", el("div", {},
    aVenir.length === 0 ? [el("p", {}, pastille("Aucun épisode", "ouvert"), " ni aujourd'hui ni demain"),
      el("p", { classe: "doux petit" }, `Aucune procédure préfectorale en ${d.zone}.`)] :
      [el("ul", { classe: "liste" }, aVenir.map((j) => { const [libelle, ton] = ETATS[j.etat] || [j.etat, "orange"]; return el("li", { classe: "ligne" },
        el("span", { classe: "etire" }, el("strong", {}, nomJour(j.date)), el("br"),
          el("span", { classe: "doux petit" }, (j.polluants || []).filter((p) => p.etat === j.etat).map((p) => p.nom).join(", "))),
        pastille(libelle, ton)); })),
      lien("https://www.airbreizh.asso.fr/", "Recommandations sur Air Breizh", "bouton")],
    el("p", { classe: "doux petit" }, SOURCE_ATMO)), f);
}

async function carteActus(flux = "ville", titre = "Actualités de la ville") {
  const f = await module("actus");
  const fl = f?.donnees?.flux?.find((x) => x.id === flux);
  if (!fl) return absent(titre);
  return carte(titre, el("ul", { classe: "liste" }, fl.articles.slice(0, 6).map((a) => el("li", {},
    lien(a.lien, a.titre), el("div", { classe: "doux petit" }, depuis(a.date))))), f);
}

// --- Bouger ---------------------------------------------------------------------------------------

const DEPARTEMENTS = { 35: "Ille-et-Vilaine", 44: "Loire-Atlantique", 56: "Morbihan", 22: "Côtes-d'Armor", 53: "Mayenne", 50: "Manche", 75: "Paris" };
const statutTrain = (x) => x.statut === "supprime" ? pastille("Supprimé", "ferme") : x.statut === "retard" ? pastille(`+${x.retard_min || "?"} min`, "jaune")
  : x.statut === "a_l_heure" ? pastille("À l'heure", "ouvert") : pastille("Horaire prévu", "neutre");

/**
 * Mon trajet en train : l'aller part de la halte de Cesson (deux sens) ; le retour, de la gare choisie (Ille-et-Vilaine,
 * départements voisins ou Paris), avec seulement les trains qui vont ensuite à Rennes ou à Cesson (comme l'app).
 * [complet] : 3 trains par sens et 4 au retour ; sinon 2.
 */
// Les trains des 24 heures à venir (comme l'app) : le soir, ceux du lendemain matin, marqués « demain ».
const dans24h = (x) => new Date(x.heure_theorique) - Date.now() < 24 * 3600e3;
const heureTrain = (d) => (jourCesson(d) === isoJour(1) ? "demain " : "") + heure(d);

async function carteTrains(complet = true) {
  const [f, r] = await Promise.all([module("trains"), module("trains_retour")]);
  if (!f) return absent("Mon trajet en train");
  const d = f.donnees, gares = r?.donnees?.gares || [];
  const n = complet ? 3 : 2;
  const corps = el("div");
  const aller = () => {
    const futurs = d.departs.filter((x) => dans24h(x) && trainVisible(x))
      .sort((a, b) => new Date(a.heure_theorique) - new Date(b.heure_theorique));
    // Message du serveur (nouvelle grille SNCF, travaux…), affiché tel quel comme dans l'app.
    return [complet && d.annonce && !d.annonce_perturbation && el("p", { classe: "petit" }, d.annonce), ...d.directions.map((dir) => {
      const liste = prochainsEtPasses(futurs.filter((x) => x.direction === dir.id), n);
      return el("div", {}, el("h3", {}, dir.libelle), liste.length === 0 ? el("p", { classe: "vide" }, "Aucun train dans les 24 prochaines heures.") :
        el("ul", { classe: "liste" }, liste.map((x) => el("li", { classe: "ligne" },
          el("span", { classe: "chiffre" }, heureTrain(x.heure_reelle || x.heure_theorique)),
          el("span", { classe: "etire" }, `${x.ligne} · ${x.destination}`), statutTrain(x)))));
    })];
  };
  const retour = (gare) => {
    const trains = prochainsEtPasses(r.donnees.departs.filter((x) => x.arret === gare && dans24h(x) && trainVisible(x))
      .sort((a, b) => new Date(a.heure_theorique) - new Date(b.heure_theorique)), complet ? 4 : 2);
    return [el("h3", {}, "Trains vers Rennes ou Cesson uniquement"),
      !r.donnees.temps_reel_disponible && el("p", { classe: "doux petit" }, "Temps réel SNCF indisponible : horaires prévus."),
      trains.length === 0 ? el("p", { classe: "vide" }, "Aucun train vers Rennes ou Cesson dans les 24 prochaines heures.") :
        el("ul", { classe: "liste" }, trains.map((x) => el("li", { classe: "ligne" },
          el("span", { classe: "chiffre" }, heureTrain(x.statut === "retard" && x.heure_reelle ? x.heure_reelle : x.heure_theorique)),
          // La gare où l'on descend, pas le terminus : un TGV Saint-Malo → Paris s'arrête à Rennes.
          el("span", { classe: "etire" }, `→ ${x.arrivee}`, el("br"),
            el("span", { classe: "doux petit" }, [x.statut !== "supprime" && `arrivée à ${heureTrain(x.heure_arrivee)}`,
              `${x.ligne} n° ${x.numero}`, x.destination !== x.arrivee && `direction ${x.destination}`].filter(Boolean).join(" · "))),
          statutTrain(x))))];
  };
  const rendre = () => {
    const gare = gares.find((g) => g.id === trajetTrain.gare);
    const sensRetour = gare && (trajetTrain.retour ?? apresMidi());
    const parDepartement = Object.entries(DEPARTEMENTS).map(([code, nom]) => [nom, code, gares.filter((g) => g.departement === code)])
      .filter(([, , liste]) => liste.length);
    remplacer(corps,
      // Perturbations générales (Bretagne, Paris-Montparnasse) : le texte de la SNCF, à déplier, comme dans l'app.
      d.resume_perturbations && el("details", {}, el("summary", {}, el("strong", {}, `⚠ ${d.resume_perturbations}`)),
        d.perturbations.map((p) => el("div", {}, el("p", { classe: "petit" }, el("strong", {}, `${p.libelle} : ${p.titre}`), el("br"), p.texte),
          p.url && el("p", {}, lien(p.url, "Vérifier mon train"))))),
      gares.length > 0 && el("div", { classe: "choix" },
        el("label", { for: "train-gare" }, "Destination"),
        el("select", { id: "train-gare", onchange: (e) => { trajetTrain.gare = e.target.value || null; trajetTrain.retour = null; enregistrerChoix(); rendre(); } },
          el("option", { value: "" }, "Aucune destination"),
          parDepartement.map(([nom, code, liste]) => el("optgroup", { label: `${nom} (${code})` },
            liste.map((g) => el("option", { value: g.id, selected: g.id === trajetTrain.gare }, g.nom)))))),
      gare && allerRetour(sensRetour, (v) => { trajetTrain.retour = v; rendre(); }),
      gare && el("p", { classe: "doux petit" }, sensRetour ? `Départs de ${gare.nom}` : "Départs de la halte de Cesson"),
      sensRetour ? retour(gare.id) : aller(),
      complet && lien(d.halte.url || "https://www.ter.sncf.com/bretagne", "Horaires TER BreizhGo", "bouton"),
    );
  };
  rendre();
  return carte("Mon trajet en train", corps, f);
}

async function carteParcRelais() {
  const corps = el("div", {}, el("p", { classe: "doux" }, "Interrogation de STAR…"));
  const c = carte("Parc relais ViaSilva", corps, null, { source: "STAR, temps réel, ODbL" });
  star("tco-parcsrelais-star-etat-tr", `idparc="CVI"`).then(([p]) => {
    if (!p) { corps.replaceChildren(el("p", { classe: "vide" }, "Parc non trouvé.")); return; }
    const ouvert = p.etatouverture === "OUVERT";
    const pct = p.capacitesoliste ? Math.round(100 * (p.capacitesoliste - p.jrdinfosoliste) / p.capacitesoliste) : 0;
    corps.replaceChildren(
      el("div", { classe: "ligne" }, el("span", { classe: "grand" }, p.jrdinfosoliste),
        el("span", { classe: "etire" }, ` places libres sur ${p.capacitesoliste}`), pastille(ouvert ? "Ouvert" : "Fermé", ouvert ? "ouvert" : "ferme")),
      el("div", { classe: "jauge", role: "img", "aria-label": `Rempli à ${pct} %` }, el("span", { style: `width:${pct}%` })),
      el("p", { classe: "doux petit" }, `Électrique : ${p.jrdinfoelectrique} / ${p.capaciteve} · PMR : ${p.jrdinfopmr} / ${p.capacitepmr}`));
  }).catch((e) => corps.replaceChildren(el("p", {}, e.message)));
  return c;
}

async function carteCarburants() {
  const f = await module("carburants");
  if (!f) return absent("Prix des carburants");
  const stations = f.donnees.stations;
  const types = [...new Map(stations.flatMap((s) => s.prix).map((p) => [p.carburant, p.libelle])).entries()];
  return carte("Prix des carburants", puces(types, types.find(([k]) => k === "gazole")?.[0] || types[0]?.[0], (code) => {
    const lignes = stations.map((s) => ({ s, p: s.prix.find((x) => x.carburant === code) })).filter((x) => x.p).sort((a, b) => a.p.prix - b.p.prix);
    const ruptures = stations.filter((s) => (s.ruptures || []).some((r) => (r.carburant || r) === code));
    return el("ul", { classe: "liste" }, lignes.map(({ s, p }, i) => {
      const ancien = Date.now() - new Date(p.maj) > 3 * 86400000;
      return el("li", { classe: "ligne" },
        el("span", { classe: "etire" }, s.lieu.nom, el("br"), el("span", { classe: `petit ${ancien ? "" : "doux"}` }, `Prix ${depuis(p.maj)}`)),
        i === 0 && !ancien && pastille("Le moins cher", "ouvert"), el("span", { classe: "chiffre" }, euros(p.prix)));
    }), ruptures.map((s) => el("li", { classe: "ligne" }, el("span", { classe: "etire" }, s.lieu.nom), pastille("Rupture", "ferme"))));
  }), f);
}

async function carteBornes() {
  const f = await module("bornes");
  if (!f) return absent("Bornes de recharge");
  return carte("Bornes de recharge", el("div", {}, el("ul", { classe: "liste" }, f.donnees.stations.slice(0, 8).map((s) => el("li", {},
    el("div", { classe: "ligne" }, el("strong", { classe: "etire" }, s.lieu.nom),
      pastille(`${Math.round(s.puissance_max)} kW`, s.puissance_max >= 50 ? "info" : "neutre")),
    el("div", { classe: "doux petit" }, [s.lieu.adresse, `${s.points} point${s.points > 1 ? "s" : ""}`, s.prises.join(", ")].filter(Boolean).join(" · ")),
    el("div", { classe: "pastilles" }, s.h24 && pastille("24 h/24", "ouvert"), s.gratuit && pastille("Gratuit", "ouvert"))))),
  el("p", { classe: "doux petit" }, "Disponibilité en temps réel non publiée en open data.")), f);
}

// --- Sortir ---------------------------------------------------------------------------------------

async function carteSaison() {
  const f = await module("agenda");
  if (!f) return absent("Saison culturelle");
  const ev = f.donnees.evenements.filter((e) => e.saison && e.au >= isoJour()).slice(0, 8);
  return carte("Saison culturelle", el("div", {},
    el("p", {}, "Les spectacles du Carré Sévigné et du Pont des Arts."),
    lien("https://billetterie.ville-cesson-sevigne.fr/", "Réserver des places", "bouton plein"),
    el("ul", { classe: "liste" }, ev.map((e) => el("li", { classe: "ligne film" },
      e.vignette && /^vignettes\/\d+\.jpg$/.test(e.vignette)
        ? el("img", { classe: "vignette", src: DONNEES + e.vignette, alt: "", loading: "lazy", width: 56, height: 56 }) : null,
      el("div", { classe: "etire" },
        el("div", { classe: "doux" }, majuscule(FMT_JOUR_COURT.format(jourCalendaire(e.du)))),
        el("strong", {}, lien(e.lien, e.titre)), " ", e.statut && pastille(e.statut, e.statut === "Nouvelle date" ? "neutre" : "ferme"),
        " ", e.categorie && pastille(e.categorie, "info"),
        el("div", { classe: "doux petit" }, [e.horaires, e.lieu].filter(Boolean).join(" · ")),
        e.vignette && e.credit_photo && el("div", { classe: "doux petit" }, `Photo ${e.credit_photo}`)))))), f);
}

const cleTitre = (t) => t.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();

// Un événement de l'agenda qui reprend une animation Billetweb : à la médiathèque, un jour de séance, l'un des titres
// commençant par l'autre (« Atelier d'écriture » pour « Atelier d'écriture créative »).
function estAnimationMediatheque(e, animations) {
  if (e.famille !== "mediatheque" && !/médiathèque/i.test(e.lieu ?? "")) return false;
  const titre = cleTitre(e.titre);
  return !!titre && animations.some((a) => {
    const autre = cleTitre(a.titre);
    return (autre.startsWith(titre) || titre.startsWith(autre))
      && a.seances.some((x) => { const j = jourCesson(x.debut); return j >= e.du && j <= e.au; });
  });
}

async function carteAgenda() {
  const f = await module("agenda");
  if (!f) return absent("Agenda");
  // Les matchs du club de handball et les animations de la médiathèque (Billetweb) ont leur carte.
  const animations = (await module("mediatheque"))?.donnees.animations ?? [];
  const ev = f.donnees.evenements.filter((e) => !e.saison && !/^Cesson Rennes Métropole Handball/i.test(e.titre)
    && !estAnimationMediatheque(e, animations) && e.au >= isoJour()).slice(0, 10);
  return carte("Agenda", el("ul", { classe: "liste" }, ev.map((e) => el("li", {},
    el("div", { classe: "doux petit" }, e.du === e.au ? majuscule(FMT_JOUR_COURT.format(jourCalendaire(e.du)))
      : `Du ${FMT_JOUR_COURT.format(jourCalendaire(e.du))} au ${FMT_JOUR_COURT.format(jourCalendaire(e.au))}`),
    el("strong", {}, lien(e.lien, e.titre)),
    el("div", { classe: "doux petit" }, [e.horaires, e.lieu].filter(Boolean).join(" · "))))), f);
}

async function carteMediatheque() {
  const f = await module("mediatheque");
  if (!f) return absent("Animations de la médiathèque");
  const fin = (x) => x.fin ? new Date(x.fin) : new Date(new Date(x.debut).getTime() + 3600000);
  const anim = f.donnees.animations
    .map((a) => ({ ...a, seances: a.seances.filter((x) => fin(x) > Date.now()) }))
    .filter((a) => a.seances.length).sort((a, b) => a.seances[0].debut.localeCompare(b.seances[0].debut)).slice(0, 8);
  const quand = (x) => `${majuscule(FMT_JOUR_COURT.format(new Date(x.debut)))} · ${heure(x.debut)}${x.fin ? "-" + heure(x.fin) : ""}`;
  return carte("Animations de la médiathèque", el("div", {},
    el("p", {}, "Ateliers, lectures et rendez-vous de la médiathèque du Pont des Arts, sur inscription."),
    !anim.length && el("p", { classe: "vide" }, "Pas d'animation annoncée pour l'instant."),
    el("ul", { classe: "liste" }, anim.map((a) => el("li", { classe: "ligne film" },
      a.vignette && /^animations\/\d+\.jpg$/.test(a.vignette)
        ? el("img", { classe: "vignette", src: DONNEES + a.vignette, alt: "", loading: "lazy", width: 56, height: 56 }) : null,
      el("div", { classe: "etire" },
        el("div", { classe: "doux" }, quand(a.seances[0])),
        el("strong", {}, a.titre),
        a.description && el("div", { classe: "doux petit" }, a.description),
        a.seances.length > 1 && el("div", { classe: "doux petit" },
          "Aussi le " + a.seances.slice(1, 4).map((x) => FMT_JOUR_COURT.format(new Date(x.debut))).join(", le "))),
      /^https:\/\/www\.billetweb\.fr\//.test(a.lien) && lien(a.lien, "Réserver", "bouton plein")))),
    lien("https://www.billetweb.fr/pro/nos-rdvs", "Toutes les animations", "bouton")), f);
}

async function carteHandball() {
  const f = await module("handball");
  if (!f) return absent("Handball à la Glaz Arena");
  const d = f.donnees;
  const matchs = d.a_venir.filter((m) => new Date(m.debut) > Date.now() - 2 * 3600000).slice(0, 6);
  const quand = (m) => m.horaire_a_confirmer ? "horaire à confirmer" : heure(m.debut);
  const [prochain] = matchs;
  const enVente = (m) => m.billetterie && /^https:\/\/billetterie\.cesson-handball\.com\//.test(m.billetterie);
  const der = d.dernier;
  const issue = der && (der.score_cesson > der.score_adversaire ? "victoire" : der.score_cesson < der.score_adversaire ? "défaite" : "match nul");
  return carte("Handball à la Glaz Arena", el("div", {},
    el("p", {}, "Les matchs à domicile du Cesson Rennes Métropole Handball."),
    !prochain && el("p", { classe: "vide" }, "Pas de match à domicile annoncé pour l'instant."),
    // Comme les séances du cinéma : une ligne par match, « Réserver » au bout quand les places sont en vente.
    matchs.length > 0 && el("ul", { classe: "liste" }, matchs.map((m, i) => el("li", { classe: "ligne film" },
      el("div", { classe: "etire" }, el("strong", {}, `Cesson – ${m.adversaire}`),
        el("div", { classe: "doux petit" }, [majuscule(FMT_JOUR_COURT.format(new Date(m.debut))), quand(m), m.tour].join(" · ")),
        m.competition?.startsWith("Coupe") && el("div", { classe: "pastilles" }, pastille(m.competition, "neutre")),
        i === 0 && !enVente(m) && el("div", { classe: "doux petit" }, "Places pas encore en vente.")),
      enVente(m) && lien(m.billetterie, "Réserver", "bouton")))),
    issue && el("p", { classe: "doux petit" }, `Dernier match à domicile : ${issue} ${der.score_cesson}-${der.score_adversaire} contre ${der.adversaire}.`),
    lien("https://www.cesson-handball.com/pro/saison", "Toute la saison du club", "bouton")), f);
}

async function carteFootball() {
  const f = await module("football");
  if (!f) return absent("Football au stade Roger Belliard");
  const matchs = f.donnees.a_venir.filter((m) => new Date(m.debut) > Date.now() - 2 * 3600000).slice(0, 6);
  const enVente = (m) => m.billetterie && /^https:\/\/www\.helloasso\.com\//.test(m.billetterie);
  const der = f.donnees.dernier;
  const issue = der && (der.score_cesson > der.score_adversaire ? "victoire" : der.score_cesson < der.score_adversaire ? "défaite" : "match nul");
  return carte("Football au stade Roger Belliard", el("div", {},
    el("p", {}, "OC Cesson, National 2 : matchs à domicile."),
    !matchs.length && el("p", { classe: "vide" }, "Pas de match à domicile annoncé pour l'instant."),
    matchs.length > 0 && el("ul", { classe: "liste" }, matchs.map((m) => el("li", { classe: "ligne film" },
      el("div", { classe: "etire" }, el("strong", {}, `Cesson – ${m.adversaire}`),
        el("div", { classe: "doux petit" }, [majuscule(FMT_JOUR_COURT.format(new Date(m.debut))),
          m.horaire_a_confirmer ? "horaire à confirmer" : heure(m.debut), m.tour].join(" · ")),
        m.competition?.startsWith("Coupe") && el("div", { classe: "pastilles" }, pastille(m.competition, "neutre"))),
      enVente(m) && lien(m.billetterie, "Réserver", "bouton")))),
    der && el("p", { classe: "doux petit" }, `Dernier match : ${issue} ${der.score_cesson}-${der.score_adversaire} contre ${der.adversaire} ` +
      `(${der.domicile ? "" : "à l'extérieur, "}${FMT_JOUR_COURT.format(jourCalendaire(der.date))}).`),
    lien("https://www.occessonfootball.com/wp/", "Le site du club", "bouton")), f);
}

const duree = (m) => m < 60 ? `${m} min` : `${Math.floor(m / 60)}h${String(m % 60).padStart(2, "0")}`;
/** « Martin Scorsese · 1h54 · Crime » (fiche TMDB publiée par le serveur). */
const ligneFiche = (f) => [f.realisateurs?.[0], f.duree_min && duree(f.duree_min), f.genres?.[0]].filter(Boolean).join(" · ");

async function carteCinema() {
  const f = await module("cinema");
  if (!f) return absent("Cinéma Le Sévigné");
  const d = f.donnees;
  const parJour = new Map();
  for (const film of d.films) for (const s of film.seances) {
    const j = new Date(s.debut).toLocaleDateString("sv-SE", { timeZone: FUSEAU });
    if (j < isoJour() || new Date(s.debut) < Date.now() - 15 * 60000) continue; // séance commencée depuis plus de 15 min
    if (!parJour.has(j)) parJour.set(j, []);
    parJour.get(j).push({ film, s });
  }
  const jours = [...parJour.keys()].sort().slice(0, 10);
  if (jours.length === 0) return carte("Cinéma Le Sévigné", el("p", { classe: "vide" }, "Pas de séance annoncée."), f);
  const libelle = (j) => j === isoJour() ? "Aujourd'hui" : j === isoJour(1) ? "Demain" : majuscule(fmt({ weekday: "long", day: "numeric" }).format(jourCalendaire(j)));
  return carte("Cinéma Le Sévigné", el("div", {},
    puces(jours.map((j) => [j, libelle(j)]), jours[0], (j) => el("ul", { classe: "liste" },
      parJour.get(j).sort((a, b) => new Date(a.s.debut) - new Date(b.s.debut)).map(({ film, s }) => el("li", { classe: "ligne film" },
        el("span", { classe: "chiffre" }, heure(s.debut)),
        film.fiche?.affiche && /^affiches\/\d+\.jpg$/.test(film.fiche.affiche)
          ? el("img", { classe: "affiche", src: DONNEES + film.fiche.affiche, alt: "", loading: "lazy", width: 48, height: 72 }) : null,
        el("div", { classe: "etire" }, el("strong", {}, film.titre),
          film.fiche && ligneFiche(film.fiche) && el("div", { classe: "doux petit" }, ligneFiche(film.fiche)),
          film.fiche?.resume && el("div", { classe: "resume" }, film.fiche.resume)),
        film.avant_premiere && pastille("Avant-première", "ouvert"), film.sortie_nationale && pastille("Sortie nationale", "ouvert"),
        (film.vo || s.version) && pastille(s.version || "VO", "neutre"), s.tarif && el("span", { classe: "doux petit" }, s.tarif),
        // « Réserver » : la page du film sur le site du cinéma (rapide), où l'on choisit sa séance ; pas de lien direct
        // par séance, la billetterie met souvent 10 à 20 s à répondre.
        film.page_salle && lien(film.page_salle, "Réserver", "bouton"))))),
    d.tarifs && el("p", { classe: "doux petit" }, majuscule(d.tarifs)),
    d.grille && lien(d.grille, "Programme du mois", "bouton")), f);
}

// Cesson d'abord, puis les deux plus proches : la carte Déchetteries (comme DECHETERIES, android/equipements/…/Equipements.kt).
const DECHETTERIES = ["equipement:decheterie", "equipement:decheterie_thorigne", "equipement:decheterie_baud"];

async function carteEquipements(garder = (e) => ![...DECHETTERIES, "equipement:service_urbanisme", "equipement:police_municipale"].includes(e.lieu.id), titre = "Équipements") {
  const f = await module("equipements");
  if (!f) return absent(titre);
  const eq = f.donnees.equipements.filter(garder);
  return carte(titre, el("ul", { classe: "liste" }, eq.map((e) => el("li", {},
    el("strong", {}, e.lieu.nom),
    e.espaces.map((s) => el("div", { classe: "ligne" }, e.espaces.length > 1 && el("span", { classe: "etire doux" }, s.nom),
      el("span", { classe: e.espaces.length > 1 ? null : "etire" }, ...etiquetteOuverture(ouverture(s.jours))))),
    e.remarque && el("p", { classe: "doux petit" }, e.remarque),
    el("div", { classe: "pastilles" }, e.telephone && tel(e.telephone), e.lieu.url && lien(e.lieu.url, "Page officielle", "bouton")))),
  ), f);
}

// --- Familles -------------------------------------------------------------------------------------

/** « 2026-12-19 » décalé de [n] jours. */
const decaler = (iso, n) => { const d = new Date(`${iso}T12:00:00Z`); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); };
/** Lundi de la semaine d'un jour ISO. */
const lundiDe = (iso) => decaler(iso, -((new Date(`${iso}T12:00:00Z`).getUTCDay() + 6) % 7));
/** Dernier jour sans classe d'une période de vacances (le jour même pour un pont). */
/** « Vacances d'Hiver » (API) → « Vacances d'hiver » : la saison prend une minuscule, pas Noël ni la Toussaint. */
const nomVacances = (p) => p.nom.replace("d'Hiver", "d'hiver").replace("de Printemps", "de printemps")
  .replace("d'Été", "d'été").replace("d'Automne", "d'automne");
/** « mercredi 1er septembre ». */
const jourLong = (iso) => FMT_JOUR.format(jourCalendaire(iso)).replace(/ 1 /, " 1er ");
/** Jour de la reprise ; pour un pont (sans reprise publiée), le jour de semaine qui suit. */
const jourDeReprise = (p) => {
  if (p.reprise) return p.reprise;
  let j = decaler(dernierJourVacances(p), 1);
  while ([0, 6].includes(new Date(`${j}T12:00:00Z`).getUTCDay())) j = decaler(j, 1);
  return j;
};
const dernierJourVacances = (p) => p.pont ? p.du : (p.reprise ? decaler(p.reprise, -1) : p.du);
const RUBRIQUES_MENU = [["hors_doeuvre", "Entrée"], ["plat", "Plat"], ["laitier", "Laitage"], ["dessert", "Dessert"], ["gouter", "Goûter"]];

/**
 * Comme vueMenus (android/familles/Familles.kt) : les puces s'arrêtent là où la cantine ferme (annoncé dessous) ;
 * pendant les vacances, un vrai menu publié est celui du centre de loisirs (tag), une simple mention est écartée ;
 * ensuite « Pas de cantine jusqu'au…, reprise le… » puis les menus de la reprise.
 */
const vraiMenu = (m) => !m.note && RUBRIQUES_MENU.some(([k]) => m[k]?.length);
const estSemaine = (iso) => ![0, 6].includes(new Date(`${iso}T12:00:00Z`).getUTCDay());
/**
 * Centre de loisirs pendant des vacances : dernier jour servi, puis fermeture jusqu'à la fin des vacances. La
 * fermeture n'est affirmée que pour un jour de semaine sans ligne dans le PDF d'un mois publié.
 */
function centreDeLoisirs(menus, p) {
  if (p.pont) return null;
  const fin = dernierJourVacances(p);
  const dans = menus.filter((m) => m.jour >= p.du && m.jour <= fin);
  const dernier = dans.filter(vraiMenu).map((m) => m.jour).sort().pop();
  if (!dernier) return null;
  const mois = new Set(menus.map((m) => m.jour.slice(0, 7)));
  const lignes = new Set(dans.map((m) => m.jour));
  let fermeDu = null;
  for (let j = decaler(dernier, 1); j <= fin; j = decaler(j, 1)) {
    if (estSemaine(j) && !lignes.has(j)) { fermeDu = mois.has(j.slice(0, 7)) ? j : null; break; }
  }
  return { dernier, fermeDu };
}
function vueMenus(menusTous, periodes, auj) {
  const periodeDe = (j) => periodes.find((p) => j >= p.du && j <= dernierJourVacances(p));
  const candidats = menusTous.filter((m) => m.jour >= auj).sort((a, b) => a.jour.localeCompare(b.jour))
    .filter((m) => !periodeDe(m.jour) || vraiMenu(m));
  const enCours = periodeDe(auj);
  const c = enCours && centreDeLoisirs(menusTous, enCours);
  const centreEnCours = c && c.dernier >= auj ? c : null;
  const premier = candidats[0]?.jour;
  const coupure = premier && periodes.filter((p) => !p.pont && p !== enCours && p.du > premier)
    .sort((a, b) => a.du.localeCompare(b.du))[0];
  const centreEnsuite = coupure ? centreDeLoisirs(menusTous, coupure) : null;
  const limites = [coupure ? (centreEnsuite ? centreEnsuite.fermeDu : coupure.du) : null, centreEnCours?.fermeDu].filter(Boolean).sort();
  const jours = candidats.filter((m) => !limites.length || m.jour < limites[0]).slice(0, 5);
  const ensuite = coupure && jours.length && coupure.du <= decaler(jours[jours.length - 1].jour, 7) ? coupure : null;
  const centre = new Set(jours.filter((m) => periodeDe(m.jour) && !periodeDe(m.jour).pont).map((m) => m.jour));
  return { jours, enCours, centreEnCours, ensuite, centreEnsuite: ensuite ? centreEnsuite : null, centre };
}

async function carteMenus() {
  const [f, v] = await Promise.all([module("familles"), module("vacances_scolaires")]);
  if (!f) return absent("Menus de la cantine");
  const auj = isoJour();
  const { jours, enCours, centreEnCours, ensuite, centreEnsuite, centre } = vueMenus(f.donnees.menus || [], v?.donnees?.periodes || [], auj);
  const long = jourLong;
  const libelle = (j) => j === auj ? "Aujourd'hui"
    : majuscule(fmt(lundiDe(j) === lundiDe(auj) ? { weekday: "short", day: "numeric" } : { weekday: "short", day: "numeric", month: "short" })
      .format(jourCalendaire(j)));
  // Après le déjeuner (14h), le menu du prochain jour.
  const apresDejeuner = Number(fmt({ hour: "numeric", hourCycle: "h23" }).format(new Date())) >= 14;
  const initial = (jours[0]?.jour === auj && apresDejeuner && jours[1]) ? jours[1].jour : jours[0]?.jour;
  const jusquau = (j) => j === auj ? "aujourd'hui" : `jusqu'au ${long(j)}`;
  const fermeture = (c, p) => c.fermeDu ? `, cantine fermée du ${long(c.fermeDu)} au ${long(dernierJourVacances(p))}` : "";
  const vacances = enCours && [
    pastille(nomVacances(enCours), "neutre"),
    el("p", {}, (centreEnCours ? `Centre de loisirs ${jusquau(centreEnCours.dernier)}${fermeture(centreEnCours, enCours)}`
      : `Pas de cantine ${jusquau(dernierJourVacances(enCours))}`) + `, reprise le ${long(jourDeReprise(enCours))}.`),
  ];
  return carte("Menus de la cantine", el("div", {},
    vacances,
    jours.length ? puces(jours.map((m) => [m.jour, libelle(m.jour)]), initial, (j) => {
      const m = jours.find((x) => x.jour === j);
      if (m.note) return el("div", {}, pastille("Pas de cantine", "neutre"), el("p", {}, m.note));
      return el("div", {}, centre.has(j) && pastille("Centre de loisirs", "info"), el("dl", { classe: "detail" }, RUBRIQUES_MENU.filter(([k]) => m[k]?.length).map(([k, nom]) => [el("dt", {}, nom), el("dd", {}, m[k].join(", "))])));
    }) : el("p", { classe: "vide" }, enCours ? "Menu de la reprise pas encore en ligne." : "Pas de menu publié pour les prochains jours (menu du mois pas encore en ligne)."),
    ensuite && el("p", {}, `Puis ${nomVacances(ensuite)[0].toLowerCase()}${nomVacances(ensuite).slice(1)}` +
      (centreEnsuite ? ` : centre de loisirs jusqu'au ${long(centreEnsuite.dernier)}${fermeture(centreEnsuite, ensuite)}` : ` à partir du ${long(ensuite.du)}`) +
      (ensuite.reprise ? `, reprise le ${long(ensuite.reprise)}` : "") + "."),
    f.donnees.restaurants && el("p", { classe: "doux petit" }, `Restaurants scolaires de ${f.donnees.restaurants}. Menu susceptible de changer selon les livraisons.`),
    f.donnees.menu_pdf && lien(f.donnees.menu_pdf, "Menu du mois (PDF)", "bouton")), f);
}

/** « dans 5 jours », « demain », « dans 3 semaines » (comme dansJours, android/familles/Vacances.kt). */
const dansJours = (n) => n === 0 ? "aujourd'hui" : n === 1 ? "demain" : n <= 13 ? `dans ${n} jours` : `dans ${Math.floor(n / 7)} semaines`;
const FMT_JOUR_MOIS = fmt({ day: "numeric", month: "short" });
/** « du 19 déc. au 3 janv. », « vendredi 7 mai » pour un pont. */
const datesVacances = (p) => p.pont ? FMT_JOUR.format(jourCalendaire(p.du))
  : !p.reprise ? `à partir du ${FMT_JOUR_MOIS.format(jourCalendaire(p.du))}`
  : `du ${FMT_JOUR_MOIS.format(jourCalendaire(p.du))} au ${FMT_JOUR_MOIS.format(jourCalendaire(dernierJourVacances(p)))}`;

/** Comme CarteVacances (android/familles/CartesFamilles.kt) : où on en est, puis le reste de l'année. */
async function carteVacances() {
  const f = await module("vacances_scolaires");
  if (!f) return absent("Vacances scolaires");
  const auj = isoJour();
  const periodes = [...f.donnees.periodes].sort((a, b) => a.du.localeCompare(b.du));
  const enCours = periodes.find((p) => p.du <= auj && dernierJourVacances(p) >= auj);
  const prochaine = enCours ? null : periodes.find((p) => p.du > auj);
  const jours = (iso) => Math.round((jourCalendaire(iso) - jourCalendaire(auj)) / 86400000);
  const suivantes = periodes.filter((p) => dernierJourVacances(p) >= auj).slice(1);
  const p = enCours || prochaine;
  return carte("Vacances scolaires", el("div", {},
    enCours ? [pastille("En vacances", "ouvert"), el("h3", {}, nomVacances(p)), el("p", {}, `Reprise ${dansJours(jours(jourDeReprise(p)))}, ${jourLong(jourDeReprise(p))}`)]
    : prochaine ? [pastille(majuscule(dansJours(jours(p.du))), "neutre"), el("h3", {}, nomVacances(p)),
      el("p", {}, p.pont ? `Pas de classe le ${datesVacances(p)}, reprise ${jourLong(jourDeReprise(p))}`
        : `Dernier jour de classe ${jourLong(decaler(p.du, -1))}, ` + (p.reprise ? `reprise ${jourLong(p.reprise)}` : "fin pas encore publiée"))]
    : el("p", { classe: "vide" }, "Calendrier de l'année suivante pas encore publié."),
    suivantes.length > 0 && el("ul", { classe: "liste vacances-suivantes" }, suivantes.map((x) => el("li", { classe: "ligne" },
      el("span", { classe: "etire" }, nomVacances(x)), el("strong", {}, datesVacances(x))))),
    el("p", { classe: "doux petit" }, `${f.donnees.zone}, académie de ${f.donnees.academie}. Dernier jour de classe : la veille du premier jour indiqué.`)), f);
}

/** Actualités publiques du portail familles, comme celles de la ville : les plus récentes en tête, avec leur date. */
async function carteInfosFamilles() {
  const f = await module("familles");
  const a = (f?.donnees?.actualites || []).filter((x) => !x.au || x.au >= isoJour()).slice(0, 6);
  if (!a.length) return absent("Infos du portail familles");
  const publiee = (iso) => `le ${fmt({ day: "numeric", month: "long", ...(iso.slice(0, 4) !== isoJour().slice(0, 4) && { year: "numeric" }) })
    .format(jourCalendaire(iso))}`;
  return carte("Infos du portail familles", el("ul", { classe: "liste" }, a.map((x) => el("li", {},
    lien(x.lien, x.titre),
    el("div", { classe: "doux petit" }, [x.publie_le && publiee(x.publie_le), x.categories?.[0]].filter(Boolean).join(" · "))))), f);
}

/** Portail familles (inscriptions, réservations, factures) et pages utiles de la ville. */
function cartePortailFamilles() {
  const LIENS = [
    ["Démarches scolaires (inscriptions)", "https://www.ville-cesson-sevigne.fr/demarches-scolaires/"],
    ["Accueil de loisirs et périscolaire (2-11 ans)", "https://www.ville-cesson-sevigne.fr/accueil_enfant_2_11_ans/"],
    ["Stages pendant les vacances", "https://www.ville-cesson-sevigne.fr/stages-vacances-scolaires/"],
    ["Relais petite enfance et modes de garde", "https://www.ville-cesson-sevigne.fr/relais-petite-enfance/"],
  ];
  return carte("Portail familles", el("div", {},
    el("p", {}, "Inscriptions à la cantine, au périscolaire et à l'accueil de loisirs, réservations et factures : tout se fait sur le portail de la ville, avec votre compte."),
    lien("https://portail-familles.ville-cesson-sevigne.fr/", "Ouvrir le portail familles", "bouton plein"),
    el("ul", { classe: "liste" }, LIENS.map(([nom, url]) => el("li", {}, lien(url, nom))))));
}

// Sorties au Pont des Arts : médiations du Pont des Arts recopiées des guides de l'année (backend/saisie/mediations.yaml).
const NIVEAUX_SCOLAIRES = [["maternelle", "Maternelle"], ["elementaire", "Élémentaire"], ["college", "Collège"], ["lycee", "Lycée"]];

// Toujours rapporté à l'ouverture, la liste étant triée par date d'ouverture.
const courtMediation = (iso) => FMT_JOUR_MOIS.format(jourCalendaire(iso));
function quandMediation(r) {
  if (r.sans_date) return "Dates à préciser";
  if (r.precision) return r.precision;
  if (r.du === r.au) return majuscule(FMT_JOUR_COURT.format(jourCalendaire(r.du)));
  if (r.du.slice(0, 7) === r.au.slice(0, 7)) return `Du ${Number(r.du.slice(8))} au ${courtMediation(r.au)}`;
  return `Du ${courtMediation(r.du)} au ${courtMediation(r.au)}`;
}

// Séances encore à venir d'un rendez-vous sur plusieurs jours : « Séances les 10 et 17 déc. ».
function seancesMediation(r, auj) {
  const l = r.du === r.au ? [] : (r.seances ?? []).filter((x) => x >= auj);
  if (!l.length) return null;
  if (l.length === 1) return `Séance le ${FMT_JOUR_COURT.format(jourCalendaire(l[0]))}`;
  const t = l.map((x, i) => i < l.length - 1 && l[i + 1].slice(0, 7) === x.slice(0, 7) ? String(Number(x.slice(8))) : courtMediation(x));
  return `Séances les ${t.slice(0, -1).join(", ")} et ${t.at(-1)}`;
}

async function carteMediations() {
  const f = await module("mediations");
  if (!f) return absent("Sorties au Pont des Arts");
  const d = f.donnees;
  const auj = isoJour();
  const liste = el("ul", { classe: "liste" });
  const afficher = (niveau) => {
    const rdv = d.rendez_vous.filter((r) => r.au >= auj && (!niveau || r.niveaux.includes(niveau)));
    liste.replaceChildren(...(rdv.length ? rdv.map((r) => el("li", {},
      el("div", { classe: "doux" }, quandMediation(r)),
      el("strong", {}, r.titre),
      [r.genre, r.par].some(Boolean) && el("div", { classe: "petit" }, [r.genre, r.par].filter(Boolean).join(" · ")),
      seancesMediation(r, auj) && el("div", { classe: "petit" }, seancesMediation(r, auj)),
      el("div", { classe: "pastilles" }, pastille(r.type, "info"), r.a_confirmer && pastille("À confirmer", "neutre"),
        el("span", { classe: "petit" }, r.classes)),
      [r.lieu, r.horaires, r.tarif].some(Boolean) && el("div", { classe: "doux petit" }, [r.lieu, r.horaires, r.tarif].filter(Boolean).join(" · ")),
      r.note && el("div", { classe: "doux petit" }, r.note),
      r.a_confirmer && el("div", { classe: "doux petit" }, el("em", {}, r.a_confirmer))))
      : [el("li", { classe: "vide" }, "Plus de rendez-vous annoncé cette année.")]));
    for (const b of puces.children) b.setAttribute("aria-pressed", String((b.dataset.cle || null) === niveau));
  };
  const puces = el("div", { classe: "puces", role: "group" },
    [["", "Tous"], ...NIVEAUX_SCOLAIRES].map(([cle, nom]) =>
      el("button", { type: "button", "data-cle": cle, onclick: () => afficher(cle || null) }, nom)));
  afficher(null);
  const nom = Object.fromEntries(NIVEAUX_SCOLAIRES);
  return carte("Sorties au Pont des Arts", el("div", {},
    el("p", {}, "Spectacles, expositions et ateliers que le Pont des Arts propose aux classes, de la maternelle au lycée."),
    puces, liste,
    el("p", { classe: "doux petit" }, d.inscriptions),
    el("p", { classe: "doux petit" }, el("em", {}, `D'après les guides des médiations ${d.annee} : le programme peut évoluer en cours d'année.`)),
    el("p", {}, el("strong", {}, `Les guides ${d.annee} : `),
      d.guides.flatMap((g, i) => [i ? " · " : "", /^https:\/\/www\.ville-cesson-sevigne\.fr\//.test(g.lien) ? lien(g.lien, nom[g.niveau] ?? g.niveau) : null]))), f);
}

// --- Pratique -------------------------------------------------------------------------------------

/**
 * Élections (comme l'app) : la prochaine et ses tours, la date limite d'inscription sur les listes électorales,
 * comment s'inscrire, les téléservices et les scrutins suivants. Fiches de Service-Public.fr.
 */
const FMT_JOUR_AN = new Intl.DateTimeFormat("fr-FR", { weekday: "long", day: "numeric", month: "long", year: "numeric" });
const FMT_MOIS_AN = new Intl.DateTimeFormat("fr-FR", { month: "long", year: "numeric" });
const jourElection = (iso, annee = true) => (annee ? FMT_JOUR_AN.format(jourCalendaire(iso)) : jourLong(iso)).replace(/^(\S+) 1 /, "$1 1er ");
const nomElection = (e) => majuscule(e.nom.replace(/^[ÉE]lections?\s+/, "").replace(/\s*\(.*\)/, ""));
const finElection = (e) => e.tours.length ? e.tours[e.tours.length - 1]
  : e.mois ? isoDe(new Date(e.annee, e.mois, 0)) : `${e.annee}-12-31`;
const isoDe = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const quandElection = (e) => e.tours.length === 1 ? jourElection(e.tours[0])
  : e.tours.length ? `${jourElection(e.tours[0], false)} et ${jourElection(e.tours[e.tours.length - 1])}`
  : e.mois ? FMT_MOIS_AN.format(new Date(e.annee, e.mois - 1, 15)) : `${e.annee}`;

function texteInscription(i) {
  const base = "Pour voter, il faut être inscrit sur les listes électorales : en ligne, par courrier ou à l'Espace Citoyen (place de Waltrop). "
    + "À 18 ans, l'inscription est automatique si le recensement a été fait ; après un déménagement, même dans Cesson, il faut signaler sa nouvelle adresse.";
  if (!i) return `${base} Inscription possible toute l'année, au plus tard le 6e vendredi avant un scrutin.`;
  if (i.date_cas_particuliers) return `${base} Après le ${jourElection(i.date_limite)}, seuls les cas particuliers (18 ans, déménagement, naturalisation…) peuvent encore s'inscrire, à la mairie, jusqu'au ${jourElection(i.date_cas_particuliers)}.`;
  return base;
}

// --- Maladies virales (Santé publique France, Odissé) -------------------------------------------
// Synthèse calculée par le serveur (tendance lissée sur deux semaines, niveau par percentiles de l'historique).
// À l'écran : « maladies virales » et « circulation », jamais « épidémie » ni « viralité ».
const NIVEAUX_MALADIES = { faible: ["faible", "ouvert"], modere: ["modéré", "info"], eleve: ["élevé", "jaune"], tres_eleve: ["très élevé", "ferme"] };
const TENDANCES_MALADIES = { hausse: ["en hausse", "↑"], baisse: ["en baisse", "↓"], stable: ["stable", "→"], inconnue: ["tendance inconnue", ""] };
const valeurMaladie = (v, pourCentMille) => pourCentMille
  ? `${(v / 1000).toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })} %`
  : Math.round(v).toLocaleString("fr-FR");
const semaineDu = (iso) => `semaine du ${jourCalendaire(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "long", timeZone: "UTC" })}`;
const pastilleNiveau = (n) => NIVEAUX_MALADIES[n] ? pastille(`Niveau ${NIVEAUX_MALADIES[n][0]}`, NIVEAUX_MALADIES[n][1]) : null;

async function carteMaladiesVirales() {
  const titre = "Maladies virales : grippe et Covid-19";
  const f = await module("epidemies");
  if (!f) return absent(titre, "Données de Santé publique France pas encore reçues.");
  const urgences = f.donnees.indicateurs.filter((i) => i.notifiable);
  const eaux = f.donnees.indicateurs.find((i) => !i.notifiable);
  const tendance = (i) => `${TENDANCES_MALADIES[i.tendance][0]} ${TENDANCES_MALADIES[i.tendance][1]}`.trim();
  const detail = (i, complement = false) => {
    const quatre = i.saison.slice(-4);
    return el("div", {},
      el("div", { classe: "ligne" }, el(complement ? "h4" : "h3", { classe: "etire" },
        complement ? `${i.maladie} dans les eaux usées de ${i.zone}` : i.maladie), pastilleNiveau(i.niveau)),
      el("p", {}, `${i.pour_cent_mille ? `${valeurMaladie(i.valeur, true)} des passages aux urgences (${i.zone})` : `Indicateur ${valeurMaladie(i.valeur, false)} (sans unité)`}, ${semaineDu(i.debut_semaine)}.`),
      quatre.length >= 2 && el("p", {}, `Sur ${quatre.length} semaines : de ${valeurMaladie(quatre[0].valeur, i.pour_cent_mille)} à ${valeurMaladie(quatre[quatre.length - 1].valeur, i.pour_cent_mille)}, ${tendance(i)}.`),
      i.meme_semaine_saison_precedente != null && el("p", { classe: "doux" }, `Même semaine l'an dernier : ${valeurMaladie(i.meme_semaine_saison_precedente, i.pour_cent_mille)}.`),
      el("table", { classe: "tableau" }, el("tbody", {}, i.saison.slice(-6).map((p) =>
        el("tr", {}, el("td", {}, semaineDu(p.debut)), el("td", {}, valeurMaladie(p.valeur, i.pour_cent_mille)))))),
      el("p", { classe: "doux" }, i.explication),
      el("p", {}, lien(i.url_source, "Données sur Odissé (Santé publique France)")));
  };
  return carte(titre, el("div", {},
    urgences.map((i) => el("div", { classe: "ligne" },
      el("p", { classe: "etire" }, el("strong", {}, `${i.maladie} : ${tendance(i)}`), el("br"),
        el("span", { classe: "doux" }, `${valeurMaladie(i.valeur, true)} des passages aux urgences (${i.zone}, ${i.semaine.split("-")[1]})`)),
      pastilleNiveau(i.niveau))),
    el("details", {}, el("summary", {}, "Voir le détail"),
      urgences.map((i) => [detail(i), i.id === "covid" && eaux ? detail(eaux, true) : null]),
      el("p", { classe: "doux" }, "Information à titre indicatif. Pour toute question de santé, consultez un professionnel.")),
    urgences[0] && el("p", { classe: "doux" }, `Source : Santé publique France (Odissé), données de la ${semaineDu(urgences[0].debut_semaine)}.`)), f);
}

// --- Délibérations du conseil municipal (Mégalis Bretagne, via data.gouv.fr) -------------------------
// Objets déjà en casse normale, noms de particuliers déjà masqués par le serveur.
async function carteDeliberations() {
  const titre = "Délibérations du conseil municipal";
  const f = await module("deliberations");
  if (!f) return absent(titre, "Délibérations pas encore reçues.");
  const d = f.donnees;
  const derniere = d.seances[0];
  const date = (iso) => jourCalendaire(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" });
  const pluriel = (n) => `${n} délibération${n > 1 ? "s" : ""}`;
  if (!derniere) return carte(titre, el("p", { classe: "vide" }, "Pas de délibération publiée pour l'instant."), f);
  const recents = [...derniere.deliberations].sort((a, b) => b.numero.localeCompare(a.numero)).slice(0, 3);
  return carte(titre, el("div", {},
    el("p", {}, el("strong", {}, `Dernier conseil : ${date(derniere.date)} – ${pluriel(derniere.deliberations.length)}`)),
    el("ul", { classe: "liste" }, recents.map((x) => el("li", { classe: "une-ligne" }, x.objet))),
    el("details", {}, el("summary", {}, "Voir la liste"),
      d.seances.map((s) => [el("h3", {}, `Conseil du ${date(s.date)} · ${pluriel(s.deliberations.length)}`),
        // Les matières de Mégalis sont sans accents et parfois fautives : on ne les montre pas.
        el("ul", { classe: "liste" }, s.deliberations.map((x) => el("li", {}, x.url_pdf ? lien(x.url_pdf, x.objet) : x.objet)))])),
    el("div", { classe: "pastilles" }, lien(d.url_jeu, "Voir les délibérations", "bouton")),
    el("p", { classe: "doux" }, "Source : Mégalis Bretagne, via data.gouv.fr · Licence Ouverte 2.0")), f);
}

async function carteElections() {
  const f = await module("elections");
  if (!f) return absent("Élections", "Calendrier des élections pas encore reçu.");
  const d = f.donnees;
  const auj = isoJour();
  const jours = (iso) => Math.round((jourCalendaire(iso) - jourCalendaire(auj)) / 86400000);
  const elections = d.elections.filter((e) => finElection(e) >= auj);
  const premiere = elections[0];
  const tour = premiere?.tours.find((t) => t >= auj);
  const n = tour ? jours(tour) : null;
  const i = premiere?.tours.length ? d.inscription : null;
  let inscription = null;
  if (i && auj <= i.date_limite) {
    inscription = el("div", { classe: "pastilles" }, pastille(`Inscription jusqu'au ${jourElection(i.date_limite, false)}`, jours(i.date_limite) <= 30 ? "jaune" : "info"));
  } else if (i && i.date_cas_particuliers && auj <= i.date_cas_particuliers) {
    inscription = el("p", { classe: "doux" }, `Inscriptions closes, sauf cas particuliers (18 ans, déménagement, naturalisation…) jusqu'au ${jourElection(i.date_cas_particuliers, false)}, à la mairie.`);
  } else if (i) {
    inscription = el("p", { classe: "doux" }, "Inscriptions closes pour ce scrutin.");
  }
  // Les scrutins suivants, réunis quand ils ont lieu ensemble (départementales et régionales en mars 2028).
  const groupes = new Map();
  for (const e of elections.slice(1)) {
    const cle = e.prochain.toLowerCase();
    if (!groupes.has(cle)) groupes.set(cle, []);
    groupes.get(cle).push(e);
  }
  const suivantes = [...groupes.values()].map((g) => {
    const noms = g.map(nomElection);
    return [noms.length === 1 ? noms[0] : noms.slice(0, -1).join(", ") + " et " + noms[noms.length - 1].toLowerCase(), quandElection(g[0])];
  });
  return carte("Élections", el("div", {},
    premiere ? [
      el("div", { classe: "ligne" }, el("h3", { classe: "etire" }, nomElection(premiere)),
        n !== null && pastille(n === 0 ? "Aujourd'hui" : n === 1 ? "Demain" : `Dans ${n} jours`, "neutre")),
      premiere.tours.length > 1
        ? premiere.tours.map((t, k) => t >= auj && el("p", {}, `${k === 0 ? "1er" : `${k + 1}d`} tour : ${jourElection(t)}`))
        : el("p", {}, majuscule(quandElection(premiere))),
    ] : el("p", { classe: "vide" }, "Pas d'élection annoncée pour l'instant."),
    inscription,
    el("p", {}, texteInscription(d.inscription)),
    el("div", { classe: "pastilles" },
      lien(d.liens.situation, "Vérifier mon inscription", "bouton plein"),
      lien(d.liens.inscription, "M'inscrire en ligne", "bouton"),
      lien(d.liens.procuration, "Faire une procuration", "bouton")),
    suivantes.length > 0 && [el("h3", {}, "Ensuite"),
      el("ul", { classe: "liste" }, suivantes.map(([nom, quand]) => el("li", { classe: "ligne" },
        el("span", { classe: "etire" }, nom), el("strong", {}, majuscule(quand))))),
      el("p", { classe: "doux petit" }, "La date exacte est fixée quelques semaines avant chaque scrutin.")],
    el("p", { classe: "petit" }, lien(d.liens.calendrier, "Dates officielles"), d.inscription && [" · ", lien(d.inscription.lien, "Dates d'inscription")])), f);
}

/**
 * Démarches (comme l'app) : carte d'identité et passeport, urbanisme, police municipale ; une rubrique dépliée à la
 * fois. Le signalement a sa propre carte (carteSignalement).
 */
async function carteDemarches() {
  const f = await module("equipements");
  const lieu = (id) => f?.donnees?.equipements?.find((e) => e.lieu.id === id);
  const accueil = (e) => e?.espaces?.[0] && el("p", {}, ...etiquetteOuverture(ouverture(e.espaces[0].jours)));
  const rubriques = [
    ["Carte d'identité et passeport", [
      el("p", {}, "1. Faites la pré-demande en ligne, gratuite, sur le seul site officiel (ANTS)."),
      el("p", {}, "2. Prenez rendez-vous à la mairie (Espace Citoyen) pour déposer le dossier et les empreintes."),
      el("div", { classe: "pastilles" },
        lien("https://www.ville-cesson-sevigne.fr/carte-nationale-didentite-cni-et-passeport/", "Prendre rendez-vous en mairie", "bouton plein"),
        lien("https://passeport.ants.gouv.fr/demarches-en-ligne", "Pré-demande sur ants.gouv.fr", "bouton")),
      el("p", { classe: "doux petit" }, "Les mineurs viennent au rendez-vous ; dès 12 ans, aussi au retrait. Délais plus longs avant l'été. Méfiez-vous des sites payants : la démarche est gratuite."),
    ]],
    ["Urbanisme", [
      el("p", {}, "Permis de construire, déclaration préalable : les demandes se déposent en ligne, sur le service de la ville."),
      lien("https://urbanisme.ville-cesson-sevigne.fr/NetADS/sve/CESSON35051", "Déposer une demande en ligne", "bouton plein"),
      el("ul", { classe: "liste" }, [
        ["Déclaration préalable", "Petits travaux (extension modeste, façade, abri…). À Cesson, aussi pour toute clôture."],
        ["Permis de construire", "Construction neuve ou agrandissement important."],
        ["Permis d'aménager", "Lotissement, aménagement de terrain."],
        ["Permis de démolir", "À Cesson, obligatoire pour démolir toute construction."],
      ].map(([nom, quand]) => el("li", {}, el("strong", {}, nom), el("div", { classe: "doux petit" }, quand)))),
      el("details", {}, el("summary", {}, "À savoir"), el("ul", { classe: "liste" }, [
        "L'arrêté s'affiche sur le terrain dès sa réception et pendant tous les travaux ; le délai de recours est de deux mois à partir de cet affichage.",
        "Une autorisation vaut 3 ans pour commencer les travaux, prorogeable deux fois un an ; des travaux arrêtés plus d'un an la rendent caduque.",
        "À renvoyer en mairie : la déclaration d'ouverture de chantier (permis de construire) et l'attestation d'achèvement et de conformité (DAACT).",
      ].map((t) => el("li", { classe: "petit" }, t)))),
      el("h3", {}, "Service urbanisme"),
      el("p", { classe: "petit" }, "Mairie annexe, 1 place de la Chalotais. Dépôt papier possible aux heures d'ouverture."),
      accueil(lieu("equipement:service_urbanisme")),
      el("div", { classe: "pastilles" }, tel("02 99 83 52 00"), lien("https://www.ville-cesson-sevigne.fr/les-autorisations-durbanisme/", "Page de la ville", "bouton")),
    ]],
    ["Police municipale", [
      el("p", {}, el("strong", {}, "En cas d'urgence, appelez le 17 (police) ou le 112.")),
      el("div", { classe: "pastilles" }, tel("17"), tel("112")),
      el("h3", {}, "Hôtel des Polices"),
      el("p", { classe: "petit" }, "6 mail de Bourgchevreuil. Police municipale et police nationale au même endroit."),
      accueil(lieu("equipement:police_municipale")),
      el("p", { classe: "doux petit" }, "Du lundi au vendredi de 9h à 18h ; le samedi de 7h à 12h, police municipale seule."),
      el("div", { classe: "pastilles" }, tel("02 99 83 52 14"), tel("06 09 35 73 92"),
        lien("mailto:police.municipale@ville-cesson-sevigne.fr", "Courriel", "bouton")),
      el("p", { classe: "petit" }, "Police nationale : ", tel("02 57 87 10 05", "02 57 87 10 05", null)),
      el("div", { classe: "pastilles" },
        lien("https://www.ville-cesson-sevigne.fr/operation-tranquilite-vacances/", "Surveillance pendant vos vacances", "bouton"),
        lien("https://www.ville-cesson-sevigne.fr/contacts/lhotel-des-polices-police-municipale-et-police-nationale/", "Page de la ville", "bouton")),
    ]],
  ];
  const blocs = rubriques.map(([titre, contenu]) => el("details", { classe: "rubrique", name: "demarches" }, el("summary", {}, titre), el("div", {}, contenu)));
  // Une rubrique ouverte à la fois, aussi dans les navigateurs qui ignorent l'attribut name des <details>.
  for (const b of blocs) b.addEventListener("toggle", () => { if (b.open) for (const x of blocs) if (x !== b) x.open = false; });
  return carte("Démarches", el("div", {}, blocs), f);
}

/** Travaux et rues fermées à Cesson (Rennes Métropole), en cours puis à venir ; comme la carte de l'app. */
const GENE = { a_eviter: ["Secteur à éviter", "rouge"], difficile: ["Circulation difficile", "orange"] };
function periodeChantier(c) {
  const auj = isoJour(), demain = isoJour(1);
  const jour = (iso) => FMT_JOUR.format(jourCalendaire(iso)).replace(/\b1 /, "1er ");
  const jourMois = (iso) => fmt({ day: "numeric", month: "long" }).format(jourCalendaire(iso)).replace(/^1 /, "1er ");
  if (c.debut <= auj) return c.fin === auj ? "aujourd'hui seulement" : c.fin === demain ? "jusqu'à demain" : `jusqu'au ${jour(c.fin)}`;
  if (c.debut === c.fin) return c.debut === demain ? "demain" : jour(c.debut);
  if (c.debut === demain) return `à partir de demain, jusqu'au ${jour(c.fin)}`;
  if (c.debut.slice(0, 7) === c.fin.slice(0, 7)) return `du ${jourMois(c.debut).split(" ")[0]} au ${jourMois(c.fin)}`;
  return `du ${jourMois(c.debut)} au ${jourMois(c.fin)}`;
}
async function carteTravaux() {
  const f = await module("travaux");
  if (!f) return absent("Travaux et rues fermées");
  const auj = isoJour();
  const actuels = f.donnees.chantiers.filter((c) => c.fin >= auj);
  const rang = (g) => ["nulle", "limitee", "difficile", "a_eviter"].indexOf(g);
  const enCours = actuels.filter((c) => c.debut <= auj).sort((a, b) => rang(b.gene) - rang(a.gene) || b.fermeture - a.fermeture);
  const aVenir = actuels.filter((c) => c.debut > auj).sort((a, b) => a.debut.localeCompare(b.debut));
  const barrees = enCours.filter((c) => c.fermeture).length, autres = enCours.length - barrees;
  const resume = enCours.length === 0 ? "Aucun chantier sur la voirie de Cesson aujourd'hui." : majuscule([
    barrees === 1 ? "1 rue barrée" : barrees > 1 ? `${barrees} rues barrées` : null,
    autres === 0 ? null : barrees > 0 ? (autres === 1 ? "1 autre chantier" : `${autres} autres chantiers`) : (autres === 1 ? "1 chantier" : `${autres} chantiers`),
  ].filter(Boolean).join(", ")) + " aujourd'hui.";
  const ligne = (c) => {
    const g = GENE[c.gene];
    const carteOsm = c.lat != null && `https://www.openstreetmap.org/?mlat=${c.lat}&mlon=${c.lon}#map=18/${c.lat}/${c.lon}`;
    return el("li", {},
      el("div", { classe: "ligne" }, el("strong", { classe: "etire" }, carteOsm ? lien(carteOsm, c.lieu) : c.lieu), g && pastille(g[0], g[1])),
      el("div", { classe: "petit" }, [c.mesures.join(" · "), periodeChantier(c)].filter(Boolean).join(", ")),
      (c.nature || c.nuit) && el("div", { classe: "doux petit" }, [c.nature, c.nuit && "De nuit"].filter(Boolean).join(" · ")));
  };
  // Carte courte, comme la vue détaillée de l'app : 3 chantiers gênants de la semaine, « Secteur à éviter » d'abord.
  const choisis = [...enCours, ...aVenir.filter((c) => c.debut <= isoJour(7))].filter((c) => c.fermeture || rang(c.gene) >= 1)
    .sort((a, b) => (b.gene === "a_eviter") - (a.gene === "a_eviter")).slice(0, 3);
  const titre = "Travaux et rues fermées", contenu = el("div", {});
  const afficher = (tout) => {
    const a = tout ? enCours : enCours.filter((c) => choisis.includes(c)), b = tout ? aVenir : aVenir.filter((c) => choisis.includes(c));
    contenu.replaceChildren(...[el("p", {}, resume),
      a.length > 0 && tout && el("h3", {}, "En ce moment"), a.length > 0 && el("ul", { classe: "liste" }, a.map(ligne)),
      b.length > 0 && el("h3", {}, tout ? "À venir" : "Dans les prochains jours"), b.length > 0 && el("ul", { classe: "liste" }, b.map(ligne)),
      !tout && a.length + b.length < actuels.length &&
        el("button", { type: "button", classe: "tout-voir", onclick: ouvrir }, `Tous les chantiers (${actuels.length}) →`),
      tout && lien("https://travaux.rennesmetropole.fr/", "Plan des travaux de la Métropole", "bouton")].filter(Boolean));
  };
  function ouvrir() {
    const corps = contenu.closest(".corps");
    afficher(true);
    pleinEcran(titre, corps, [...corps.parentElement.querySelectorAll(":scope > .fraicheur")]);
    document.querySelector("dialog.plein-ecran").addEventListener("close", () => afficher(false));
  }
  afficher(false);
  return carte(titre, contenu, f);
}

/**
 * Signaler un problème (comme l'app) : photo prise avec le téléphone, position à coller dans le formulaire, puis
 * formulaire de la ville ou de la Métropole. Rien n'est envoyé par la page : la photo reste dans le navigateur, à
 * partager ou enregistrer, et la position ne sort que si l'on la copie.
 */
function carteSignalement() {
  const apercu = el("div");
  const choix = el("input", { type: "file", accept: "image/*", capture: "environment", classe: "cache", "aria-label": "Prendre une photo" });
  const boutonPhoto = el("button", { type: "button", classe: "bouton plein", onclick: () => choix.click() }, "Prendre une photo");
  let adresse = null;
  choix.addEventListener("change", () => {
    const fichier = choix.files?.[0];
    if (!fichier) return;
    const url = URL.createObjectURL(fichier);
    const nom = `Signalement_${isoJour()}.${(fichier.type.split("/")[1] || "jpg").replace("jpeg", "jpg")}`;
    const partage = navigator.canShare?.({ files: [fichier] }) && el("button", { type: "button", classe: "bouton", onclick: () =>
      navigator.share({ files: [fichier], text: adresse || undefined }).catch(() => {}) }, "Partager");
    apercu.replaceChildren(el("div", { classe: "ligne" },
      el("img", { src: url, alt: "Photo du signalement", classe: "photo-signalement" }),
      el("div", { classe: "etire" },
        el("p", { classe: "petit" }, "Enregistrez-la, puis joignez-la au formulaire (« Pièce jointe »)."),
        el("div", { classe: "pastilles" }, el("a", { href: url, download: nom, classe: "bouton" }, "Enregistrer"), partage))));
    boutonPhoto.textContent = "Reprendre la photo";
    boutonPhoto.classList.remove("plein");
  });
  const lieu = el("div");
  const boutonLieu = el("button", { type: "button", classe: "bouton", onclick: () => {
    if (!navigator.geolocation) { boutonLieu.textContent = "Position indisponible"; return; }
    boutonLieu.textContent = "Recherche de votre position…";
    navigator.geolocation.getCurrentPosition((p) => {
      const lat = p.coords.latitude.toFixed(5), lon = p.coords.longitude.toFixed(5);
      adresse = `Position GPS : ${lat}, ${lon} — https://www.openstreetmap.org/?mlat=${lat}&mlon=${lon}#map=19/${lat}/${lon}`;
      const copier = el("button", { type: "button", classe: "bouton", onclick: () => navigator.clipboard?.writeText(adresse)
        .then(() => { copier.textContent = "Copiée, à coller dans « Lieu »"; }, () => {}) }, "Copier la position");
      lieu.replaceChildren(el("p", {}, `Position GPS : ${lat}, ${lon}`), copier);
    }, () => { boutonLieu.textContent = "Position indisponible"; }, { maximumAge: 60000, timeout: 15000, enableHighAccuracy: true });
  } }, "Ajouter ma position");
  lieu.append(boutonLieu, el("p", { classe: "doux petit" }, "Ou décrivez-le dans le formulaire : rue, numéro, repère proche."));
  return carte("Signaler un problème", el("div", {},
    el("p", {}, "Un jeu cassé, une branche tombée, un trou dans la chaussée, un lampadaire éteint : prenez une photo, ajoutez votre position, puis envoyez-les par le formulaire du bon service."),
    el("h3", {}, "1. La photo"), choix, boutonPhoto, apercu,
    el("h3", {}, "2. Le lieu"), lieu,
    el("h3", {}, "3. L'envoi"),
    el("p", { classe: "petit" }, "À la ville : parcs, espaces verts et aires de jeux, élagage, chemins piétons, bâtiments publics, plaques de rue, propreté."),
    lien("https://www.ville-cesson-sevigne.fr/faire-un-signalement/", "Signaler à la ville", "bouton plein"),
    el("p", { classe: "petit" }, "À Rennes Métropole : voirie (trou, barrière, ralentisseur), éclairage public, eau et assainissement, déchets."),
    el("div", { classe: "pastilles" },
      lien("https://demarches.rennes.fr/RENNES.Guichet/workflow_url?ECITIZ_ACTIVITY_PATH=Citoyen&IDCOLLECTIVITE=RENNES&TS=SVE&TASK=CREATE_SVE&THEMATIQUE=SIGNAL", "Formulaire de la Métropole", "bouton"),
      tel("02 23 62 10 10")),
    el("p", { classe: "doux petit" }, "Par téléphone : 8h30-17h30 en semaine, 9h-12h30 le samedi. Aussi par l'application « Ici Rennes »."),
    el("p", { classe: "doux petit" }, "La photo et votre position restent dans votre navigateur : la page n'envoie rien."),
  ), null, { source: "Formulaires de la Ville de Cesson-Sévigné et de Rennes Métropole" });
}

async function carteCollecte() {
  const f = await module("collecte");
  if (!f) return absent("Ma collecte de déchets");
  const d = f.donnees;
  const flux = new Map(d.flux.map((x) => [x.id, x]));
  const prochains = d.flux.map((x) => d.passages.filter((p) => p.flux === x.id && p.date >= isoJour()).sort((a, b) => a.date.localeCompare(b.date))[0])
    .filter(Boolean).sort((a, b) => a.date.localeCompare(b.date));
  const avis = (d.avis || []).filter((a) => a.au >= isoJour());
  const quand = (j) => j === isoJour() ? "Aujourd'hui" : j === isoJour(1) ? "Demain" : majuscule(fmt({ weekday: "long", day: "numeric", month: "short" }).format(jourCalendaire(j)));
  return carte("Ma collecte de déchets", el("div", {},
    el("ul", { classe: "liste" }, prochains.map((p) => { const x = flux.get(p.flux); return el("li", { classe: "ligne" },
      el("span", { classe: "etire" }, `Bac ${x.bac} · ${x.nom}`, el("br"), el("span", { classe: "doux petit" }, majuscule(x.regle))),
      el("strong", {}, quand(p.date))); })),
    avis.map((a) => el("p", {}, pastille("Avis", "jaune"), " ", a.texte)),
    d.conseil && el("p", { classe: "doux petit" }, d.conseil),
    el("p", { classe: "doux petit" }, `${d.public}.`),
    d.url && lien(d.url, "Page de la ville", "bouton")), f);
}

/** « Seulement à Cesson », « À Thorigné-Fouillard et à la Plaine de Baud » (comme libelleSites, android/pratique/…/Decheterie.kt). */
function libelleSites(ids, sites) {
  const noms = ids.map((id) => sites.find((s) => s.id === id)?.nom).filter(Boolean);
  return noms.length === 1 ? `Seulement à ${noms[0]}` : "À " + noms.join(" et à ");
}

// Les trois déchetteries se complètent : ce que toutes acceptent, puis ce que seules certaines acceptent.
function complementarite(d) {
  const groupe = (titre, dechets, ton) => dechets.length > 0 && [el("h3", {}, titre),
    el("div", { classe: "pastilles" }, dechets.map((x) => pastille(x, ton)))];
  const reemploi = d.sites.filter((s) => s.reemploi).map((s) => s.id);
  return [
    d.sites.filter((s) => s.fermeture_exceptionnelle)
      .map((s) => el("p", {}, pastille(`Fermeture exceptionnelle à ${s.nom} : ${s.fermeture_exceptionnelle}`, "ferme"))),
    el("p", {}, el("strong", {}, "Les trois se complètent :"), " certains déchets ne vont que dans l'une ou l'autre."),
    d.repartition.map((r) => groupe(libelleSites(r.sites, d.sites), r.dechets, "info")),
    groupe("Dans aucune des trois", d.nulle_part, "ferme"),
    reemploi.length > 0 && el("p", {}, `Espace réemploi ${libelleSites(reemploi, d.sites).replace(/^./, (c) => c.toLowerCase())} : déposez-y les objets encore en bon état.`),
    groupe("Acceptés partout", d.partout, "neutre"),
  ];
}

async function carteDechetterie() {
  const [eq, dech] = await Promise.all([module("equipements"), module("decheterie")]);
  const liste = DECHETTERIES.map((id) => eq?.donnees?.equipements?.find((x) => x.lieu.id === id)).filter(Boolean);
  if (!liste.length) return absent("Déchetteries");
  const d = dech?.donnees;
  // Cesson et ses deux voisines, ouvertes ou fermées maintenant ; les déchets acceptés sont ceux de Cesson.
  return carte("Déchetteries", el("div", {},
    // Deux lignes, comme l'app : le nom et l'état, puis quand elle ouvre et l'adresse.
    el("ul", { classe: "liste" }, liste.map((e) => { const [etat, quand] = etiquetteOuverture(ouverture(e.espaces[0]?.jours));
      return el("li", {},
        el("div", { classe: "ligne" }, el("strong", { classe: "etire" }, e.lieu.nom), etat),
        el("div", { classe: "doux petit" }, [quand?.replace(/^ · /, "").trim(), e.lieu.adresse].filter(Boolean).join(" · "))); })),
    d && (d.sites?.length > 1 ? complementarite(d) : [
      d.fermeture_exceptionnelle && el("p", {}, pastille(`Fermeture exceptionnelle à Cesson : ${d.fermeture_exceptionnelle}`, "ferme")),
      el("h3", {}, "Déchets acceptés à Cesson"), el("div", { classe: "pastilles" }, d.acceptes.map((x) => pastille(x, "neutre"))),
      d.refuses.length > 0 && el("p", {}, `Non acceptés : ${d.refuses.join(", ")}.`),
      d.reemploi && el("p", {}, "Espace réemploi : déposez-y les objets encore en bon état.")]),
    liste[0].remarque && el("p", { classe: "doux petit" }, liste[0].remarque),
    d && el("p", { classe: "doux petit" }, "Déchets acceptés : Rennes Métropole (ODbL)."),
    el("div", { classe: "pastilles" }, liste[0].telephone && tel(liste[0].telephone),
      lien("https://dechets.metropole.rennes.fr/carte-et-horaires-des-decheteries/", "Horaires de toutes les déchetteries", "bouton"))), eq);
}

/** Comme CarteEauPotable (android/eau/…/CarteEauPotable.kt) : contrôle sanitaire des réseaux nord et sud de Cesson. */
async function carteEauPotable() {
  const f = await module("eau_potable");
  if (!f) return absent("Eau du robinet", "Résultats du contrôle sanitaire pas encore reçus.");
  const jourMois = (iso) => fmt({ day: "numeric", month: "long" }).format(jourCalendaire(iso)).replace(/^1 /, "1er ");
  const durete = (n) => n < 7 ? "eau très douce" : n < 15 ? "eau douce" : n < 25 ? "eau moyennement dure" : n < 42 ? "eau dure" : "eau très dure";
  const bilan = (s) => { const n = s.prelevements_12_mois, a = n === 1 ? "1 analyse" : `${n} analyses`;
    return s.non_conformes_12_mois === 0 ? `${a} du réseau en 12 mois, ${n === 1 ? "conforme" : "toutes conformes"}`
      : `${a} du réseau en 12 mois, dont ${s.non_conformes_12_mois} non conforme${s.non_conformes_12_mois > 1 ? "s" : ""}`; };
  return carte("Eau du robinet", el("div", {},
    f.donnees.secteurs.map((s) => el("div", { classe: "secteur-eau" },
      el("h3", {}, s.quartier.startsWith("Toute") ? s.quartier : `${s.quartier} de Cesson`, " ",
        pastille(s.conforme ? "Conforme" : "Non conforme", s.conforme ? "ouvert" : "ferme")),
      el("p", { classe: "doux petit" }, `Analyse du ${jourMois(s.dernier_prelevement)}${s.lieu_prelevement ? ` à ${s.lieu_prelevement}` : ""} · ${bilan(s)}`),
      el("p", {}, s.conclusion),
      el("ul", { classe: "liste" }, s.mesures.map((m) => el("li", { classe: "ligne" },
        el("span", { classe: "etire" }, m.nom, el("br"), el("span", { classe: "doux petit" },
          [m.code === "durete" && m.nombre != null ? durete(m.nombre) : m.limite ? `limite ${m.limite}` : null, jourMois(m.date)].filter(Boolean).join(" · "))),
        el("strong", {}, m.valeur)))))),
    el("p", { classe: "doux petit" }, "Votre secteur dépend de votre adresse. Les mesures sont celles de la dernière analyse de chaque paramètre ; « limite » est la limite de qualité réglementaire."),
    f.donnees.lien && lien(f.donnees.lien, "Résultats du contrôle sanitaire", "bouton")), f);
}

async function carteEau() {
  const f = await module("usages_eau");
  if (!f) return absent("Usage de l'eau");
  const d = f.donnees;
  const ton = { vigilance: "jaune", alerte: "orange", alerte_renforcee: "orange", crise: "rouge" }[d.niveau] || "ouvert";
  const libelle = { vigilance: "Vigilance sécheresse", alerte: "Alerte sécheresse", alerte_renforcee: "Alerte renforcée", crise: "Crise sécheresse" }[d.niveau] || "Pas de restriction";
  return carte("Usage de l'eau", el("div", {},
    el("p", {}, pastille(libelle, ton), d.depuis ? ` depuis le ${fmt({ day: "numeric", month: "long" }).format(new Date(d.depuis))}` : ""),
    (d.usages || []).length > 0 && el("details", {}, el("summary", {}, `${d.usages.length} usages limités ou interdits`),
      el("ul", { classe: "liste" }, d.usages.map((u) => el("li", {}, el("strong", {}, u.nom), el("div", { classe: "petit" }, u.regle))))),
    d.arrete && lien(d.arrete, "Arrêté préfectoral", "bouton"),
    lien("https://vigieau.gouv.fr/", "VigiEau", "bouton")), f);
}

async function cartePharmacies() {
  const f = await module("pharmacies");
  if (!f) return absent("Pharmacies");
  const liste = f.donnees.pharmacies.map((p) => ({ p, o: ouverture(p.jours) }))
    .sort((a, b) => (b.o.ouvert - a.o.ouvert) || ((a.o.prochaine || Infinity) - (b.o.prochaine || Infinity)));
  const ouvertes = liste.filter((x) => x.o.ouvert).length;
  return carte(ouvertes === 0 ? "Pharmacie de garde" : "Pharmacies", el("div", {},
    el("p", {}, ouvertes === 0 ? "Aucune pharmacie de Cesson n'est ouverte en ce moment."
      : `${ouvertes} pharmacie${ouvertes > 1 ? "s" : ""} de Cesson ouverte${ouvertes > 1 ? "s" : ""} en ce moment.`),
    ouvertes === 0 && el("p", {}, "Pharmacie de garde : ", lien("https://pharmacie-de-garde.ameli.fr/", "ameli.fr"), " ; la nuit, le ", tel("3237", "3237", null), "."),
    el("ul", { classe: "liste" }, liste.map(({ p, o }) => el("li", {},
      el("strong", {}, p.lieu.nom), el("div", {}, ...etiquetteOuverture(o)),
      el("div", { classe: "doux petit" }, p.lieu.adresse || ""), p.telephone && tel(p.telephone))))), f);
}

function carteUrgences() {
  return carte("Urgences", el("div", {},
    el("p", {}, el("strong", {}, "Urgence vitale : "), tel("15", "15 (SAMU)"), " ", tel("112", "112"), " ", tel("18", "18 (pompiers)"), " ", tel("17", "17 (police)")),
    el("p", {}, "Médecin de garde, le soir et le week-end : ", tel("116117", "116 117")),
    el("h3", {}, "Urgences de l'hôpital privé"),
    el("p", {}, "Ouvertes 24 h/24, 7 j/7 · 3 rue du Chêne Germain, Cesson-Sévigné."),
    el("p", {}, "De 18 h 30 à 8 h, appelez le 15 avant de vous déplacer : c'est obligatoire dans la métropole rennaise."),
    lien("https://www.vivalto-sante.fr/hopitaux-prives-rennais-cesson-sevigne/urgences", "Site de l'hôpital", "bouton")),
  null, { source: "Numéros nationaux d'urgence ; hôpital privé Cesson-Sévigné" });
}

// Accessibilité des lieux (acceslibre) : recherche et détail dépliable, comme dans l'app.
const FAMILLES_LIEUX = [["", "Tous"], ["services_publics", "Services publics"], ["sante", "Santé"], ["loisirs", "Culture et sport"],
  ["restauration", "Restaurants et hôtels"], ["commerces", "Commerces et services"]];

function pastillesAcces(a) {
  const r = [];
  if (a.entree_plain_pied === true) r.push(pastille("Entrée de plain-pied", "ouvert"));
  else if (a.entree_plain_pied === false && (a.entree_rampe || a.entree_ascenseur)) r.push(pastille(a.entree_rampe ? "Rampe à l'entrée" : "Ascenseur à l'entrée", "info"));
  else if (a.entree_plain_pied === false) r.push(pastille(a.entree_marches > 0 ? `${a.entree_marches} marche${a.entree_marches > 1 ? "s" : ""} à l'entrée` : "Marches à l'entrée", "neutre"));
  if (a.stationnement_pmr === true) r.push(pastille("Place réservée sur place", "ouvert"));
  else if (a.stationnement_pmr_proche === true) r.push(pastille("Place réservée à proximité", "info"));
  if (a.sanitaires && a.sanitaires_adaptes) r.push(pastille("Sanitaires adaptés", "ouvert"));
  if ((a.malentendants || []).length) r.push(pastille("Équipement malentendants", "info"));
  if (!r.length) r.push(pastille("Peu renseigné", "neutre"));
  return r;
}

function detailsAcces(e) {
  const a = e.acces, d = [];
  const stat = a.stationnement_pmr ? "Place réservée dans l'établissement." : a.stationnement_pmr_proche ? "Place réservée à moins de 200 m."
    : a.stationnement_pmr === false && a.stationnement_pmr_proche === false ? "Pas de place réservée à proximité." : null;
  if (stat) d.push(["Stationnement", stat]);
  if (a.arret_transport) d.push(["Transports", "Arrêt de bus ou de métro à moins de 200 m."]);
  if (a.chemin_plain_pied != null) d.push(["Depuis la rue", a.chemin_plain_pied ? "Chemin de plain-pied." : "Marches, pente ou obstacle sur le chemin."]);
  const entree = [a.entree_plain_pied === true ? "de plain-pied" : a.entree_plain_pied === false
    ? [a.entree_marches > 0 ? `${a.entree_marches} marche${a.entree_marches > 1 ? "s" : ""}` : "marches ou ressaut", a.entree_rampe && `rampe ${a.entree_rampe}`, a.entree_ascenseur && "ascenseur"].filter(Boolean).join(", ") : null,
  a.entree_largeur_cm && `porte d'au moins ${a.entree_largeur_cm} cm`, a.entree_appel && "sonnette ou aide à l'entrée"].filter(Boolean);
  if (entree.length) d.push(["Entrée", majuscule(entree.join(", ")) + "."]);
  const accueil = [a.accueil_plain_pied != null && (a.accueil_plain_pied ? "De plain-pied jusqu'à l'accueil" : "Marches ou obstacle jusqu'à l'accueil"),
    a.personnel_forme != null && (a.personnel_forme ? "personnel formé à l'accueil des personnes handicapées" : "personnel non formé à l'accueil des personnes handicapées")].filter(Boolean);
  if (accueil.length) d.push(["Accueil", majuscule(accueil.join(", ")) + "."]);
  if ((a.malentendants || []).length) d.push(["Malentendants", majuscule(a.malentendants.join(", ")) + "."]);
  if (a.sanitaires != null) d.push(["Sanitaires", a.sanitaires ? (a.sanitaires_adaptes ? "Adaptés." : a.sanitaires_adaptes === false ? "Non adaptés." : "Adaptation non renseignée.") : "Pas de sanitaires."]);
  if (e.commentaire) d.push(["Commentaire", `« ${e.commentaire} »`]);
  if (e.mis_a_jour) d.push(["Fiche", `Mise à jour le ${fmt({ day: "numeric", month: "long", year: "numeric" }).format(jourCalendaire(e.mis_a_jour))}.`]);
  return d;
}

/**
 * Associations (comme l'app) : une entrée par association, ses activités et ses publics, sa présentation et son site
 * en dépliant. Ni contact, ni téléphone, ni courriel : pour les joindre, leur site ou l'annuaire de la Ville.
 */
const libellePublic = (p) => /jeunes|5 ans/i.test(p) ? "Moins de 5 ans" : /enfant|ado/i.test(p) ? "Enfants et ados" : p;

async function carteAssociations() {
  const f = await module("associations");
  if (!f) return absent("Associations", "Annuaire pas encore reçu.");
  const tous = f.donnees.associations;
  const champ = el("input", { type: "search", placeholder: "Danse, judo, musique…", "aria-label": "Chercher une association" });
  let pub = "", tout = false;
  const resultats = el("div", { "aria-live": "polite" });
  const afficher = () => {
    const mots = sansAccents(champ.value).split(/[\s,'’-]+/).filter(Boolean);
    const cle = (a) => sansAccents([a.nom, ...a.activites].join(" "));
    const liste = tous.filter((a) => (!pub || a.publics.includes(pub)) &&
      mots.every((m) => (cle(a) + " " + sansAccents(a.presentation || "")).includes(m)))
      .sort((a, b) => (mots.every((m) => cle(a).includes(m)) ? 0 : 1) - (mots.every((m) => cle(b).includes(m)) ? 0 : 1));
    const vus = tout || mots.length ? liste : liste.slice(0, 6);
    resultats.replaceChildren(
      liste.length === 0 ? el("p", { classe: "vide" }, mots.length ? "Aucune association trouvée. L'annuaire de la Ville ne liste que les associations qui s'y sont inscrites." : "Aucune association pour ce public.")
        : el("ul", { classe: "liste" }, vus.map((a) => el("li", {},
          el("details", { classe: "association" }, el("summary", {}, el("div", { classe: "ligne" },
            a.logo && /^logos-associations\/[\w-]+\.png$/.test(a.logo)
              ? el("img", { classe: "vignette logo", src: DONNEES + a.logo, alt: "", loading: "lazy", width: 44, height: 44 }) : null,
            el("div", { classe: "etire" }, el("strong", {}, a.nom),
              el("div", { classe: "doux petit" }, majuscule(a.activites.join(", "))),
              el("div", { classe: "pastilles" }, a.publics.map((p) => pastille(libellePublic(p), "neutre")))))),
          a.presentation ? el("p", { classe: "texte-long" }, a.presentation) : el("p", { classe: "doux petit" }, "Pas de présentation dans l'annuaire."),
          a.site && lien(a.site, "Site de l'association", "bouton"))))),
      !mots.length && liste.length > 6 ? el("button", { type: "button", classe: "bouton", onclick: () => { tout = !tout; afficher(); } },
        tout ? "Afficher moins" : `Toutes les associations (${liste.length})`) : "");
  };
  champ.addEventListener("input", () => { tout = false; afficher(); });
  const filtres = puces([["", "Tous"], ...f.donnees.publics.map((p) => [p, libellePublic(p)])], "",
    (k) => { pub = k; tout = false; afficher(); return document.createTextNode(""); });
  afficher();
  return carte("Associations", el("div", {}, champ, filtres, resultats,
    el("p", { classe: "doux petit" }, "Pour joindre une association : son site, ou ses coordonnées dans l'annuaire de la Ville."),
    lien(f.donnees.annuaire, "Annuaire de la Ville", "bouton")), f, { classe: "large" });
}

async function carteAccessibilite() {
  const f = await module("accessibilite");
  if (!f) return absent("Accessibilité des lieux");
  const tous = f.donnees.etablissements;
  const champ = el("input", { type: "search", placeholder: `Chercher parmi ${tous.length} lieux (mairie, piscine…)`, "aria-label": "Chercher un lieu" });
  let famille = "", tout = false;
  const resultats = el("div", { "aria-live": "polite" });
  const afficher = () => {
    const mots = sansAccents(champ.value).split(/[\s,'’-]+/).filter(Boolean);
    const liste = tous.filter((e) => (!famille || e.famille === famille) &&
      mots.every((m) => sansAccents([e.lieu.nom, e.activite, e.lieu.adresse].join(" ")).includes(m)));
    const vus = tout ? liste : liste.slice(0, 6);
    resultats.replaceChildren(
      liste.length === 0 ? el("p", { classe: "vide" }, "Aucun lieu trouvé.") : el("ul", { classe: "liste" }, vus.map((e) => el("li", {},
        el("details", {}, el("summary", {}, el("strong", {}, e.lieu.nom), el("div", { classe: "doux petit" }, [e.activite, e.lieu.adresse].filter(Boolean).join(" · ")),
          el("div", { classe: "pastilles" }, pastillesAcces(e.acces))),
        (() => { const d = detailsAcces(e); return d.some(([k]) => k !== "Fiche") ? el("dl", { classe: "detail" }, d.map(([k, v]) => [el("dt", {}, k), el("dd", {}, v)]))
          : el("p", {}, "La fiche ne décrit pas encore l'accessibilité de ce lieu."); })(),
        e.lieu.url && lien(e.lieu.url, "Fiche acceslibre (à compléter si besoin)", "bouton"))))),
      liste.length > 6 && el("button", { type: "button", classe: "bouton", onclick: () => { tout = !tout; afficher(); } }, tout ? "Afficher moins" : `Tous les lieux (${liste.length})`));
  };
  champ.addEventListener("input", () => { tout = false; afficher(); });
  const filtres = puces(FAMILLES_LIEUX, "", (k) => { famille = k; tout = false; afficher(); return document.createTextNode(""); });
  afficher();
  return carte("Accessibilité des lieux", el("div", {},
    el("p", {}, "Entrée, stationnement, accueil, sanitaires : ce que disent les fiches acceslibre, remplies par les établissements et des contributeurs."),
    champ, filtres, resultats), f, { classe: "large" });
}

async function carteDefibrillateurs() {
  const f = await module("defibrillateurs");
  if (!f) return absent("Défibrillateurs");
  const liste = f.donnees.defibrillateurs;
  const resultats = el("div");
  const afficher = (position) => {
    const avecDist = liste.map((d) => ({ d, m: position && d.lieu.coord ? distance(position, d.lieu.coord) : null }));
    if (position) avecDist.sort((a, b) => (a.m ?? Infinity) - (b.m ?? Infinity));
    resultats.replaceChildren(el("ul", { classe: "liste" }, avecDist.slice(0, 6).map(({ d, m }) => el("li", {},
      el("div", { classe: "ligne" }, el("strong", { classe: "etire" }, d.lieu.nom), m != null && el("span", { classe: "chiffre" }, m < 1000 ? `${Math.round(m / 10) * 10} m` : `${(m / 1000).toLocaleString("fr-FR", { maximumFractionDigits: 1 })} km`)),
      el("div", { classe: "doux petit" }, d.lieu.adresse || ""),
      pastille(d.exterieur && d.libre_acces ? "Dehors, accès libre" : d.libre_acces ? "Accès libre aux heures du lieu" : "Accès restreint",
        d.exterieur && d.libre_acces ? "ouvert" : d.libre_acces ? "info" : "neutre")))));
  };
  const bouton = el("button", { type: "button", classe: "bouton", onclick: () => {
    if (!navigator.geolocation) return;
    bouton.textContent = "Recherche de votre position…";
    navigator.geolocation.getCurrentPosition((p) => { bouton.remove(); afficher({ lat: p.coords.latitude, lon: p.coords.longitude }); },
      () => { bouton.textContent = "Position indisponible"; }, { maximumAge: 600000, timeout: 15000 });
  } }, "Les plus proches de moi");
  afficher(null);
  return carte("Défibrillateurs", el("div", {},
    el("p", {}, el("strong", {}, "Arrêt cardiaque : "), "appelez le 15 (ou le 112), massez, et faites apporter un défibrillateur."),
    tel("15", "Appeler le 15"), " ", bouton, el("p", { classe: "doux petit" }, "Votre position reste dans votre navigateur : elle ne sert qu'à trier la liste."),
    resultats), f);
}
function distance(a, b) {
  return Math.hypot((b.lon - a.lon) * 111320 * Math.cos(a.lat * Math.PI / 180), (b.lat - a.lat) * 110540);
}

const formaterDistance = (m) => m < 1000 ? `${Math.round(m / 10) * 10} m` : `${(m / 1000).toLocaleString("fr-FR", { maximumFractionDigits: 1 })} km`;

// --- Food trucks (HelloTrucks) : comme FoodTrucks.kt et CarteFoodTrucks.kt (android/pratique) ----------------------

/** « 11:30 » → « 11h30 », « 14:00 » → « 14h ». */
const heureCourte = (h) => `${+h.slice(0, 2)}h${h.slice(3) === "00" ? "" : h.slice(3)}`;
/** Comme PassageCamion.aLieu (FoodTrucks.kt) : la prochaine date fait foi ; au-delà, le rythme habituel hors absences. */
function passageALieu(p, jour) {
  if (p.jour !== (joursemaine(jour) + 6) % 7 + 1) return false;
  if (p.prochain && jour <= p.prochain) return jour === p.prochain;
  if (p.prochain && p.periodicite) return false; // date suivante inconnue
  return !(p.absences || []).some((a) => jour >= a.debut && (!a.fin || jour <= a.fin));
}
/**
 * Journées avec des food trucks, sur une semaine, à partir de la semaine type du serveur. Aujourd'hui, sans les
 * services terminés ; absent s'ils le sont tous. Fin avant début : le service se termine après minuit.
 */
function journeesFoodTrucks(d, auj, maintenant) {
  const camions = new Map(d.camions.map((c) => [c.id, c]));
  const feries = new Map((d.jours_feries || []).map((f) => [f.jour, f.nom]));
  return [0, 1, 2, 3, 4, 5, 6].map((n) => {
    const jour = decaler(auj, n);
    const services = d.passages.filter((p) => passageALieu(p, jour) && camions.has(p.camion) && (n > 0 || p.fin <= p.debut || p.fin > maintenant))
      .map((p) => ({ ...p, camion: camions.get(p.camion), enService: n === 0 && p.debut <= maintenant }));
    return { jour, services, ferie: feries.get(jour) };
  }).filter((j) => j.services.length);
}
/** Du plus proche au plus loin si la position est connue, sinon par heure de début. Le marché tient sur une ligne. */
function lignesFoodTrucks(services, position) {
  const marche = services.filter((s) => s.marche).sort((a, b) => a.camion.nom.localeCompare(b.camion.nom, "fr"));
  const lignes = [...services.filter((s) => !s.marche).map((s) => [s]), ...(marche.length ? [marche] : [])].map((g) => {
    const distances = position ? g.filter((s) => s.lieu.coord).map((s) => distance(position, s.lieu.coord)) : [];
    return { services: g, marche: g[0].marche, lieu: g[0].lieu, enService: g.some((s) => s.enService),
      debut: g.map((s) => s.debut).sort()[0], fin: g.map((s) => s.fin).sort().at(-1), m: distances.length ? Math.min(...distances) : null };
  });
  return lignes.sort((a, b) => (position ? (a.m ?? 1e9) - (b.m ?? 1e9) : 0) || a.debut.localeCompare(b.debut) || a.fin.localeCompare(b.fin)
    || a.services[0].camion.nom.localeCompare(b.services[0].camion.nom, "fr"));
}
/** Comme texteRienAujourdhui (FoodTrucks.kt) : la carte s'ouvre sur un autre jour, on le dit. */
function texteRienAujourdhui(d, prochaine, auj) {
  if (prochaine.jour === auj) return null;
  const passes = d.passages.some((p) => passageALieu(p, auj)) && !(d.jours_feries || []).some((f) => f.jour === auj);
  const debut = `${passes ? "Plus" : "Pas"} de food truck aujourd'hui.`;
  if (prochaine.ferie) return debut;
  return `${debut} Prochain passage : ${prochaine.jour === decaler(auj, 1) ? "demain, " : ""}${FMT_JOUR.format(jourCalendaire(prochaine.jour))}.`;
}
const NB_FOOD_TRUCKS = 2;

async function carteFoodTrucks() {
  const titre = "Food trucks";
  const f = await module("food_trucks");
  if (!f) return absent(titre, "Passages pas encore reçus.");
  const auj = isoJour();
  const maintenant = fmt({ hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).format(new Date());
  const journees = journeesFoodTrucks(f.donnees, auj, maintenant);
  if (!journees.length) return carte(titre, el("p", { classe: "vide" }, "Aucun passage annoncé cette semaine."), f);
  let position = null, tout = false, choisi = journees[0].jour, recherche = "";
  const resultats = el("div");
  const horaires = (x) => pastille(x.enService ? `jusqu'à ${heureCourte(x.fin)}` : `${heureCourte(x.debut)} – ${heureCourte(x.fin)}`, x.enService ? "ouvert" : "neutre");
  const photo = (c) => c.vignette && /^food-trucks\/[a-z0-9-]+\.jpg$/.test(c.vignette)
    ? el("img", { classe: "vignette camion", src: DONNEES + c.vignette, alt: "", loading: "lazy", width: 84, height: 56 })
    : el("span", { classe: "vignette camion sans-photo", "aria-hidden": "true" }, "🍔");
  const plan = (lieu) => lieu.coord && lien(`https://www.openstreetmap.org/?mlat=${lieu.coord.lat}&mlon=${lieu.coord.lon}#map=18/${lieu.coord.lat}/${lieu.coord.lon}`, "Voir sur la carte");
  const ligneCamion = (c, x, details) => el("div", { classe: "ligne film" }, photo(c), el("div", { classe: "etire" }, details));
  const ligne = (l) => {
    const c = l.services[0].camion;
    const tete = el("div", { classe: "ligne" }, el("strong", { classe: "etire" }, l.marche ? `Marché : ${l.services.length} food trucks` : c.nom),
      l.m != null && el("span", { classe: "chiffre" }, formaterDistance(l.m)));
    if (l.marche) return el("li", {}, tete, horaires(l), " ", el("span", { classe: "doux petit" }, l.lieu.nom),
      tout && el("ul", { classe: "liste" }, l.services.map((s) => el("li", {}, ligneCamion(s.camion, s, [lien(s.camion.lien, s.camion.nom),
        el("div", {}, horaires(s), " ", el("span", { classe: "doux petit" }, [s.periodicite, s.camion.cuisines.join(", ")].filter(Boolean).join(" · ")))])))));
    return el("li", {}, ligneCamion(c, l, [tete,
      el("div", { classe: tout ? null : "une-ligne" }, horaires(l), " ", el("span", { classe: "petit" }, c.cuisines.join(", "))),
      el("div", { classe: `doux petit${tout ? "" : " une-ligne"}` }, l.lieu.nom),
      tout && l.services[0].periodicite && el("div", { classe: "doux petit" }, `Passage ${l.services[0].periodicite}`),
      tout && l.lieu.adresse && l.lieu.adresse !== l.lieu.nom && el("div", { classe: "doux petit" }, l.lieu.adresse),
      el("div", { classe: "petit liens" }, plan(l.lieu), lien(c.lien, "Fiche HelloTrucks"))]));
  };
  /** Toute la journée en plein écran ; la carte reprend sa forme courte au retour. */
  const ouvrir = (ev) => {
    const corps = ev.currentTarget.closest(".corps");
    tout = true; afficher();
    pleinEcran(titre, corps, [...corps.parentElement.querySelectorAll(":scope > .fraicheur")]);
    document.querySelector("dialog.plein-ecran").addEventListener("close", () => { tout = false; afficher(); });
  };
  const localiser = () => {
    recherche = "Recherche de votre position…"; afficher();
    navigator.geolocation.getCurrentPosition((p) => { position = { lat: p.coords.latitude, lon: p.coords.longitude }; afficher(); },
      () => { recherche = "Position indisponible"; afficher(); }, { maximumAge: 600000, timeout: 15000 });
  };
  function afficher() {
    const j = journees.find((x) => x.jour === choisi);
    const fini = j === journees[0] && texteRienAujourdhui(f.donnees, j, auj);
    const annonce = fini && el("p", {}, fini);
    if (j.ferie) {
      resultats.replaceChildren(...[annonce].filter(Boolean), el("p", {}, `${majuscule(FMT_JOUR.format(jourCalendaire(j.jour)))} : jour férié (${j.ferie}). Les camions ne suivent peut-être pas leurs horaires habituels, vérifiez sur leur fiche HelloTrucks.`),
        lien("https://hellotrucks.app/35-cesson-sevigne?utm_source=cesson-app", "Voir sur HelloTrucks", "bouton"));
      return;
    }
    const lignes = lignesFoodTrucks(j.services, position);
    const tri = lignes.length < 2 ? null : position ? el("p", { classe: "doux petit" }, "Du plus proche au plus loin de vous")
      : navigator.geolocation && el("button", { type: "button", classe: "bouton", onclick: localiser }, recherche || "Les plus proches de moi");
    resultats.replaceChildren(...[annonce, tri, el("ul", { classe: "liste" }, (tout ? lignes : lignes.slice(0, NB_FOOD_TRUCKS)).map(ligne)),
      !tout && (lignes.length > NB_FOOD_TRUCKS || lignes.some((l) => l.marche)) &&
        el("button", { type: "button", classe: "tout-voir", onclick: ouvrir }, `Tout voir (${j.services.length}) →`)].filter(Boolean));
  }
  const libelle = (j) => j === auj ? "Aujourd'hui" : majuscule(fmt({ weekday: "short", day: "numeric" }).format(jourCalendaire(j)));
  const jours = puces(journees.map((j) => [j.jour, libelle(j.jour)]), choisi, (j) => { choisi = j; afficher(); return resultats; });
  // Comme l'app : tri automatique quand le navigateur a déjà l'autorisation ; sinon, rien n'est demandé sans un appui.
  navigator.permissions?.query({ name: "geolocation" }).then((p) => { if (p.state === "granted") localiser(); }).catch(() => {});
  return carte(titre, el("div", {}, jours,
    el("p", { classe: "doux petit" }, "Horaires habituels, à vérifier auprès du camion. Votre food truck préféré n'est pas là ? ",
      lien("https://hellotrucks.app/ajouter-un-food-truck?utm_source=cesson-app", "Invitez-le à s'inscrire sur HelloTrucks."))), f);
}

// --- À vélo : comme Velo.kt et CarteVelo.kt (android/pratique) ---------------------------------------------------

const PARKING_VELO = { arceaux: ["Arceaux", "neutre"], abrite: ["Abrité", "ouvert"], box: ["Box", "ouvert"], securise: ["Sécurisé", "ouvert"] };
async function carteVelo() {
  const titre = "À vélo";
  const f = await module("velo");
  if (!f) return absent(titre, "Parkings vélos pas encore reçus.");
  let position = null, tout = false, proteges = false, recherche = "";
  const contenu = el("div");
  // Avec la position, du plus proche au plus loin ; sinon l'ordre du fichier (abrités et sécurisés d'abord).
  const trier = (liste) => position ? liste.map((x) => ({ ...x, m: x.lieu.coord ? distance(position, x.lieu.coord) : null })).sort((a, b) => (a.m ?? Infinity) - (b.m ?? Infinity)) : liste;
  const ligne = (x, badge, details) => el("li", {},
    el("div", { classe: "ligne" },
      el("span", { classe: "etire" }, x.lieu.coord ? lien(`https://www.openstreetmap.org/?mlat=${x.lieu.coord.lat}&mlon=${x.lieu.coord.lon}#map=19/${x.lieu.coord.lat}/${x.lieu.coord.lon}`, x.lieu.nom) : x.lieu.nom),
      x.m != null && el("span", { classe: "chiffre" }, formaterDistance(x.m)), badge),
    details && el("div", { classe: "doux petit" }, details));
  const parking = (p) => ligne(p, pastille(...(PARKING_VELO[p.type] || [p.type, "neutre"])),
    [p.places && `${p.places} place${p.places > 1 ? "s" : ""}`, p.acces, p.lieu.adresse].filter(Boolean).join(" · "));
  const localiser = () => {
    recherche = "Recherche de votre position…"; afficher();
    navigator.geolocation.getCurrentPosition((p) => { position = { lat: p.coords.latitude, lon: p.coords.longitude }; afficher(); },
      () => { recherche = "Position indisponible"; afficher(); }, { maximumAge: 600000, timeout: 15000 });
  };
  /** Tous les parkings en plein écran ; la carte reprend sa forme courte au retour. */
  const ouvrir = (ev) => {
    const corps = ev.currentTarget.closest(".corps");
    tout = true; afficher();
    pleinEcran(titre, corps, [...corps.parentElement.querySelectorAll(":scope > .fraicheur")]);
    document.querySelector("dialog.plein-ecran").addEventListener("close", () => { tout = proteges = false; afficher(); });
  };
  function afficher() {
    const parkings = trier(f.donnees.parkings.filter((p) => !proteges || p.type !== "arceaux")), gonflages = trier(f.donnees.gonflages);
    contenu.replaceChildren(...[
      position ? el("p", { classe: "doux petit" }, "Du plus proche au plus loin de vous")
        : navigator.geolocation && el("button", { type: "button", classe: "bouton", onclick: localiser }, recherche || "Les plus proches de moi"),
      el("h3", {}, "Stationnement"),
      tout && el("div", { classe: "puces" }, el("button", { type: "button", "aria-pressed": String(proteges), onclick: () => { proteges = !proteges; afficher(); } }, "Abrités ou sécurisés")),
      el("ul", { classe: "liste" }, (tout ? parkings : parkings.slice(0, 3)).map(parking)),
      el("h3", {}, "Gonflage"),
      el("ul", { classe: "liste" }, (tout ? gonflages : gonflages.slice(0, 2)).map((g) =>
        ligne(g, pastille(g.reparation ? "Gonflage et outils" : "Gonflage", "info"), g.lieu.adresse))),
      !tout && el("button", { type: "button", classe: "tout-voir", onclick: ouvrir }, `Tous les parkings (${f.donnees.parkings.length}) →`),
      tout && el("p", { classe: "doux petit" }, "Relevés de Rennes Métropole, qui peuvent être incomplets."),
    ].filter(Boolean));
  }
  afficher();
  // Comme l'app : tri automatique quand le navigateur a déjà l'autorisation ; sinon, rien n'est demandé sans un appui.
  navigator.permissions?.query({ name: "geolocation" }).then((p) => { if (p.state === "granted") localiser(); }).catch(() => {});
  return carte(titre, contenu, f);
}

// --- Balades : comme Balades.kt et CarteBalades.kt (android/pratique) ---------------------------------------------

const dureeBalade = (m) => m < 60 ? `${m} min` : `${Math.floor(m / 60)} h${m % 60 ? ` ${String(m % 60).padStart(2, "0")}` : ""}`;
const kmBalade = (km) => `${km.toLocaleString("fr-FR", { maximumFractionDigits: 1 })} km`;

/** Le tracé d'une balade, sur la limite de Cesson et la Vilaine. */
function planBalade(b) {
  const { cos_lat0: k, x0, y0, etendue } = CARTE.projection, E = 1000;
  const ligne = (pts) => pts.map(([x, y]) => `${(x * E).toFixed(1)},${(y * E).toFixed(1)}`).join(" ");
  const traces = b.traces.map((t) => t.map(([lat, lon]) => [(lon * k - x0) / etendue, (y0 - lat) / etendue]));
  const depart = [(b.depart.coord.lon * k - x0) / etendue, (y0 - b.depart.coord.lat) / etendue];
  const tous = [...traces.flat(), depart], xs = tous.map((p) => p[0] * E), ys = tous.map((p) => p[1] * E);
  const gauche = Math.min(...xs), haut = Math.min(...ys), l = Math.max(...xs) - gauche, h = Math.max(...ys) - haut, marge = 0.06 * Math.max(l, h);
  return el("figure", { classe: "plan" }, svg("svg", { class: "plan-balade", role: "img", "aria-label": `Tracé de la balade ${b.nom}`,
    viewBox: [gauche - marge, haut - marge, l + 2 * marge, h + 2 * marge].map((n) => n.toFixed(1)).join(" ") },
    svg("polygon", { class: "plan-commune", points: ligne(CARTE.contour) }),
    CARTE.vilaine.map((m) => svg("polyline", { class: "plan-vilaine", points: ligne(m) })),
    traces.map((t) => svg("polyline", { class: "trace-balade", points: ligne(t) })),
    svg("circle", { class: "depart-balade", cx: depart[0] * E, cy: depart[1] * E, r: Math.max(l, h) / 60 })));
}

/** Comme Balade.gpx (Balades.kt). */
function gpxBalade(b) {
  const xml = (t) => t.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
  const { lat, lon } = b.depart.coord;
  return `<?xml version="1.0" encoding="UTF-8"?>\n<gpx version="1.1" creator="Cesson'App" xmlns="http://www.topografix.com/GPX/1/1">\n` +
    `<metadata><name>${xml(b.nom)}</name><copyright author="OpenStreetMap contributors"><license>https://opendatacommons.org/licenses/odbl/1-0/</license></copyright></metadata>\n` +
    `<wpt lat="${lat}" lon="${lon}"><name>${xml(`Départ : ${b.depart.nom}`)}</name></wpt>\n<trk><name>${xml(b.nom)}</name>\n` +
    b.traces.map((t) => `<trkseg>${t.map(([la, lo]) => `<trkpt lat="${la}" lon="${lo}"/>`).join("")}</trkseg>\n`).join("") + "</trk>\n</gpx>\n";
}
function telechargerGpx(b) {
  const url = URL.createObjectURL(new Blob([gpxBalade(b)], { type: "application/gpx+xml" }));
  el("a", { href: url, download: `${b.id}.gpx` }).click();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

async function carteBalades() {
  const titre = "Balades";
  const f = await module("balades");
  if (!f?.donnees.balades.length) return absent(titre, "Balades pas encore reçues.");
  let tout = false, mode = "pied";
  const contenu = el("div");
  const ligne = (b) => el("li", {},
    el("div", { classe: "ligne" }, el("span", { classe: "etire" }, b.nom), el("span", { classe: "chiffre" }, kmBalade(b.longueur_km))),
    el("div", { classe: "doux petit" }, `Environ ${dureeBalade(b.duree_min)} · ${b.depart.nom}`));
  const fiche = (b) => el("li", {},
    el("div", { classe: "ligne" }, el("strong", { classe: "etire" }, b.nom), b.commune && pastille(b.commune)),
    el("div", { classe: "chiffre" }, `${kmBalade(b.longueur_km)} · environ ${dureeBalade(b.duree_min)}`),
    b.description && el("div", {}, b.description),
    el("div", { classe: "doux petit" }, `Départ : ${b.depart.nom}`),
    b.balisage && el("div", { classe: "doux petit" }, `Balisage : ${b.balisage.toLowerCase()}`),
    b.traces.length ? planBalade(b) : el("div", { classe: "doux petit" }, "Tracé non publié : suivez les panneaux depuis le départ."),
    el("div", { classe: "pastilles" },
      lien(`https://www.openstreetmap.org/?mlat=${b.depart.coord.lat}&mlon=${b.depart.coord.lon}#map=17/${b.depart.coord.lat}/${b.depart.coord.lon}`, "Voir le départ", "bouton"),
      b.traces.length > 0 && el("button", { type: "button", classe: "bouton", onclick: () => telechargerGpx(b) }, "Exporter en GPX"),
      b.lien && lien(b.lien, "Page officielle", "bouton")));
  const ouvrir = (ev) => {
    const corps = ev.currentTarget.closest(".corps");
    tout = true; afficher();
    pleinEcran(titre, corps, [...corps.parentElement.querySelectorAll(":scope > .fraicheur")]);
    document.querySelector("dialog.plein-ecran").addEventListener("close", () => { tout = false; afficher(); });
  };
  function afficher() {
    const choisies = f.donnees.balades.filter((b) => b.mode === mode);
    contenu.replaceChildren(...[
      el("div", { classe: "puces", role: "group" }, [["pied", "À pied"], ["velo", "À vélo"]].map(([m, nom]) =>
        el("button", { type: "button", "aria-pressed": String(m === mode), onclick: () => { mode = m; afficher(); } }, nom))),
      el("ul", { classe: "liste" }, tout ? choisies.map(fiche) : choisies.filter((b) => !b.commune).slice(0, 3).map(ligne)),
      !tout && el("button", { type: "button", classe: "tout-voir", onclick: ouvrir }, `Toutes les balades (${f.donnees.balades.length}) →`),
      tout && el("p", { classe: "doux petit" }, "Durées sans pause, à titre indicatif. Le tracé peut différer du terrain : suivez le balisage sur place, et évitez les bords de Vilaine en période de crue. Tracés : © les contributeurs d'OpenStreetMap."),
    ].filter(Boolean));
  }
  afficher();
  return carte(titre, contenu, f);
}

// --- À propos -------------------------------------------------------------------------------------

// Maladies virales et délibérations : une ligne par jeu de données, avec son intitulé exact (comme l'app), à la place
// de la ligne générale du module.
const JEUX_DETAILLES = {
  velo: [
    ["Parkings vélos sur Rennes Métropole", "Rennes Métropole", "https://data.rennesmetropole.fr/explore/dataset/parkings_velos_sur_rennes_metropole/"],
    ["Stations de réparation et gonflage pour vélo sur Rennes Métropole", "Rennes Métropole", "https://data.rennesmetropole.fr/explore/dataset/stations-reparation-velo/"],
    ["Aménagements cyclables sur Rennes Métropole", "Rennes Métropole", "https://data.rennesmetropole.fr/explore/dataset/amenagement_cyclable/"],
  ],
  balades: [
    ["Tracés des balades à pied et à vélo", "Contributeurs d'OpenStreetMap", "https://www.openstreetmap.org/copyright"],
    ["Randonnée pédestre et course à pied : départs et distances", "Ville de Cesson-Sévigné", "https://www.ville-cesson-sevigne.fr/transitions/randonnee-pedestre-et-course-a-pieds/"],
  ],
  epidemies: [
    ["Grippe : Passages aux urgences et Actes SOS Médecins (Département)", "Santé publique France (Odissé, réseau OSCOUR®)",
      "https://odisse.santepubliquefrance.fr/explore/dataset/grippe-passages-aux-urgences-et-actes-sos-medecins-departement/information/"],
    ["COVID-19 : Passages aux urgences et Actes SOS Médecins (Département)", "Santé publique France (Odissé, réseau OSCOUR®)",
      "https://odisse.santepubliquefrance.fr/explore/dataset/covid-19-passages-aux-urgences-et-actes-sos-medecins-departement/information/"],
    ["SUM'eau : Surveillance du COVID-19 dans les eaux usées", "Santé publique France (Odissé, SUM'eau)",
      "https://odisse.santepubliquefrance.fr/explore/dataset/sum-eau-indicateurs/information/"],
  ],
  deliberations: [
    ["Délibérations des organismes adhérents de Mégalis Bretagne", "Mégalis Bretagne, via data.gouv.fr",
      "https://www.data.gouv.fr/datasets/deliberations-des-organismes-adherents-de-megalis-bretagne"],
  ],
};

async function carteSources() {
  const m = await fetch(`${DONNEES}manifest.json`, { cache: "no-cache" }).then((r) => r.json()).catch(() => null);
  const noms = Object.keys(m?.modules || {}).sort();
  const fichiers = (await Promise.all(noms.map(module))).filter(Boolean);
  const sources = [...new Map(fichiers.map((f) => [f.meta.source, f])).values()].flatMap((f) =>
    (JEUX_DETAILLES[f.module] || [[f.meta.source, null, f.meta.url_source]]).map(([titre, producteur, url]) =>
      ({ titre, producteur, url, licence: f.meta.licence, recupere_le: f.meta.recupere_le })));
  return carte("Sources et licences", el("div", {},
    el("p", {}, "Les données proviennent de sources publiques, sauf les passages des food trucks, repris avec l'accord de HelloTrucks. Chacune est citée avec sa licence."),
    el("ul", { classe: "liste" }, sources.map((s) => el("li", {}, s.url ? lien(s.url, s.titre) : s.titre,
      el("div", { classe: "doux petit" }, [s.producteur, `Licence : ${s.licence}`, `mis à jour ${depuis(s.recupere_le)}`].filter(Boolean).join(" · "))))),
    el("p", { classe: "doux petit" }, "Prochains passages du métro et des bus, parc relais : STAR (Rennes Métropole, Keolis Rennes), temps réel, ODbL. " +
      "Qualité de l'air et pollens : source Atmo France / AASQA. Éphéméride : calculée dans votre navigateur avec Astronomy Engine (Don Cross, licence MIT)."),
    el("img", { classe: "logo-tmdb", src: "icones/tmdb.svg", alt: "Logo de The Movie Database (TMDB)", width: 96, height: 12 }),
    el("p", { classe: "doux petit" }, "Fiches des films : The Movie Database (TMDB), liens Wikipédia et Allociné par Wikidata (CC0). " +
      "This product uses the TMDB API but is not endorsed or certified by TMDB. Vignettes des spectacles : OpenAgenda " +
      "(Ville de Cesson-Sévigné), avec le crédit de chaque photo. Animations de la médiathèque : Médiathèque du Pont des Arts, via Billetweb. Sorties au Pont des Arts : guides des médiations du Pont des Arts (Ville de Cesson-Sévigné), recopiés à la main.")), null, { classe: "large" });
}

function carteAPropos() {
  return carte("À propos", el("div", {},
    el("p", {}, el("strong", {}, "Cesson'App"), ", version web : l'information pratique de Cesson-Sévigné, à partir de données publiques. Éditée par Yogi Studio."),
    el("p", {}, "Aucun compte, aucune publicité, aucune donnée collectée."),
    el("p", {}, "Application non officielle : elle n'est éditée ni par la Ville de Cesson-Sévigné ni par Rennes Métropole. Elle ne remplace ni les canaux officiels de la ville, ni Vigicrues, ni FR-Alert."),
    el("p", {}, "Sur Android, l'application ajoute la météo du matin, les rappels de collecte, les alertes (bus, pollens, vigilance) et le widget."),
    el("div", { classe: "pastilles" }, lien("https://www.ville-cesson-sevigne.fr/", "Ville de Cesson-Sévigné", "bouton"), lien("https://www.vigicrues.gouv.fr/", "Vigicrues", "bouton"),
      lien("https://fr-alert.gouv.fr/", "FR-Alert", "bouton"), lien("https://www.star.fr/", "STAR", "bouton")),
    el("p", {}, "Une idée, une erreur ? ", el("a", { href: "#idees" }, "Vos idées / signaler une erreur"))), null, { classe: "large" });
}

// Comme l'écran « Vos idées » de l'app : la messagerie s'ouvre avec un message prêt à compléter.
function carteVosIdees() {
  const ecrire = (sujet, texte) => el("a", { classe: "bouton plein", href: `mailto:yogistudiofr@gmail.com?subject=${encodeURIComponent(`Cesson'App : ${sujet}`)}` }, texte);
  return carte("Vos idées / signaler une erreur", el("div", {},
    el("p", {}, "Un horaire faux, une fermeture oubliée, une idée de rubrique ? Écrivez-nous : c'est le moyen le plus rapide de corriger l'application."),
    el("p", { classe: "doux" }, "Votre messagerie s'ouvre avec un message prêt à compléter. Rien n'est envoyé sans votre accord."),
    el("div", { classe: "pastilles" }, ecrire("signaler une erreur", "Signaler une erreur"), ecrire("une idée", "Proposer une idée")),
    el("p", { classe: "doux petit" }, "Adresse : yogistudiofr@gmail.com")), null, { classe: "large" });
}

// --- Onglets --------------------------------------------------------------------------------------

const ONGLETS = {
  // Mêmes onglets, mêmes cartes, dans le même ordre et sous le même nom (puces de raccourci) que l'app
  // (android/app/…/ui/Accueil.kt).
  aujourdhui: { titre: "Aujourd'hui", cartes: [[carteMeteo, "Météo"], [carteEphemeride, "Éphéméride"],
    [carteMonTrajet, "Mon trajet réseau Star"], [() => carteTrains(false), "Mon trajet en train"],
    [() => carteCirculation(false), "Circulation"], [carteAir, "Qualité de l'air"], [carteFoodTrucks, "Food trucks"], [() => carteActus(), "Actualités de la ville"]] },
  bouger: { titre: "Se déplacer", cartes: [[carteDeparts, "Métro et bus ViaSilva"], [carteParcRelais, "Parc relais ViaSilva"],
    [carteTrains, "Mon trajet en train"], [carteMonTrajet, "Mon trajet réseau Star"], [carteArretsProches, "Arrêts à proximité"], [carteCirculation, "Circulation"],
    [carteTravaux, "Travaux et rues fermées"], [carteVelo, "À vélo"], [carteCarburants, "Prix des carburants"], [carteBornes, "Bornes de recharge"]] },
  sortir: { titre: "Sortir", cartes: [[carteSaison, "Saison culturelle"], [carteAgenda, "Agenda"],
    [carteMediatheque, "Animations de la médiathèque"], [carteHandball, "Handball à la Glaz Arena"],
    [carteFootball, "Football au stade Roger Belliard"], [carteCinema, "Cinéma Le Sévigné"],
    [carteBalades, "Balades"],
    [() => carteEquipements(), "Équipements"]] },
  familles: { titre: "Écoles", cartes: [[carteMenus, "Menus de la cantine"], [carteVacances, "Vacances scolaires"],
    [carteInfosFamilles, "Infos familles"], [cartePortailFamilles, "Portail familles"], [carteMediations, "Sorties au Pont des Arts"]] },
  environnement: { titre: "Env. / Santé", cartes: [[carteAir, "Qualité de l'air"], [cartePollens, "Indice pollen"],
    [carteEpisodes, "Épisodes de pollution"], [carteMaladiesVirales, "Maladies virales"], [cartePharmacies, "Pharmacies"],
    [carteUrgences, "Urgences"], [carteDefibrillateurs, "Défibrillateurs"], [carteVilaine, "La Vilaine et les crues"],
    [carteEau, "Usage de l'eau"], [carteEauPotable, "Eau du robinet"]] },
  pratique: { titre: "Pratique", cartes: [[carteDemarches, "Démarches"], [carteElections, "Élections"],
    [carteDeliberations, "Délibérations du conseil municipal"],
    [carteSignalement, "Signaler un problème"], [carteCollecte, "Ma collecte de déchets"], [carteDechetterie, "Déchetteries"],
    [carteAccessibilite, "Accessibilité des lieux"], [carteAssociations, "Associations"]] },
  // Pages du menu ⋮, comme dans l'app (sans Réglages ni Guide de démarrage, propres à Android).
  idees: { titre: "Vos idées / signaler une erreur", page: true, cartes: [[carteVosIdees]] },
  sources: { titre: "Sources et licences", page: true, cartes: [[carteSources]] },
  apropos: { titre: "À propos", page: true, cartes: [[carteAPropos]] },
};

let rendu = 0;
async function afficher() {
  const id = (location.hash.slice(1) in ONGLETS) ? location.hash.slice(1) : "aujourdhui";
  const onglet = ONGLETS[id];
  document.title = id === "aujourdhui" ? "Cesson'App" : `${onglet.titre} · Cesson'App`;
  for (const a of document.querySelectorAll(".onglets a")) {
    if (a.dataset.onglet === id) { a.setAttribute("aria-current", "page"); a.scrollIntoView({ block: "nearest", inline: "center" }); }
    else a.removeAttribute("aria-current");
  }
  const main = document.getElementById("contenu");
  const numero = ++rendu;
  main.replaceChildren(el("p", { classe: "doux" }, "Chargement…"));
  const cartes = await Promise.all(onglet.cartes.map(([f, nom]) =>
    Promise.resolve().then(f).catch((e) => absent(nom || "Carte indisponible", e.message))));
  const tete = id === "aujourdhui" ? await bandeaux() : [];
  if (numero !== rendu) return; // un autre onglet a été choisi entre-temps
  // Puces de raccourci en tête de l'onglet, comme dans l'app : un appui fait défiler jusqu'à la carte.
  const raccourcis = !onglet.page && cartes.length >= 2 && el("nav", { classe: "raccourcis large", "aria-label": `Cartes de ${onglet.titre}` },
    onglet.cartes.map(([, nom], i) => el("button", { type: "button", onclick: () => cartes[i].scrollIntoView({ behavior: "smooth", block: "start" }) }, nom)));
  main.replaceChildren(...[raccourcis, ...tete, ...cartes].filter(Boolean));
}

// Menu ⋮ : s'ouvre d'un appui, se ferme au choix d'une page, d'un appui à côté ou avec Échap.
const boutonMenu = document.getElementById("menu-bouton");
function ouvrirMenu(ouvert) {
  document.getElementById("menu-liste").hidden = !ouvert;
  boutonMenu.setAttribute("aria-expanded", String(ouvert));
}
boutonMenu.addEventListener("click", () => ouvrirMenu(boutonMenu.getAttribute("aria-expanded") !== "true"));
document.addEventListener("click", (ev) => { if (!document.getElementById("menu").contains(ev.target)) ouvrirMenu(false); });
document.addEventListener("keydown", (ev) => { if (ev.key === "Escape") ouvrirMenu(false); });
window.addEventListener("hashchange", () => { ouvrirMenu(false); afficher(); window.scrollTo(0, 0); });
document.getElementById("actualiser").addEventListener("click", async (ev) => {
  const b = ev.currentTarget;
  b.classList.add("tourne");
  cache.clear();
  await afficher();
  setTimeout(() => b.classList.remove("tourne"), 400);
});
// Les horaires temps réel vieillissent vite : on recharge en revenant sur l'onglet après plus de 2 minutes.
let quitte = 0;
document.addEventListener("visibilitychange", () => {
  if (document.hidden) quitte = Date.now();
  else if (quitte && Date.now() - quitte > 120000) { cache.clear(); afficher(); }
});
afficher();
// Le service worker sert l'appli depuis son cache : après une mise à jour du site, l'ancienne version s'afficherait
// jusqu'à la visite suivante. Quand la nouvelle version prend la main, on recharge la page une fois.
if ("serviceWorker" in navigator) {
  const dejaControle = !!navigator.serviceWorker.controller;
  let recharge = false;
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    if (dejaControle && !recharge) { recharge = true; location.reload(); }
  });
  navigator.serviceWorker.register("sw.js").then((reg) => {
    document.addEventListener("visibilitychange", () => { if (!document.hidden) reg.update().catch(() => {}); });
  }).catch(() => {});
}

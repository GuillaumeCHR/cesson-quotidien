"""Image d'en-tête de la fiche App Store (iOS 27) : 3840 x 1646, PNG sans transparence.

    python3 docs/app-store/composer-entete.py [--reperes]

Le repère de l'icône au bord de la Vilaine. Le sujet tient dans la zone sûre d'Apple (1646 x 661, à partir de
x = 1097, y = 493), le décor peut être rogné. Ni texte (le nom est déjà sur la fiche), ni marque, ni appareil.
--reperes : dessine la zone sûre, pour contrôler. Rendu par Chrome sans interface.
"""
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image

ICI = Path(__file__).resolve().parent
L, H = 3840, 1646


def arbre(x, y, t, c="#2F6B4F"):
    return (f'<g transform="translate({x},{y}) scale({t})"><rect x="-7" y="-60" width="14" height="60" rx="5" fill="#5B4A3A"/>'
            f'<ellipse cx="0" cy="-118" rx="56" ry="76" fill="{c}"/><path d="M0,-194 A56,76 0 0 1 0,-42 A90,90 0 0 0 0,-194" fill="#1F4D38" opacity=".35"/></g>')


def maison(x, y, t, mur="#F6F3EC", toit="#4C5B66", l=150, h=95):
    fen = "".join(f'<rect x="{a}" y="{-h + 26}" width="24" height="32" rx="3" fill="#F2C94C"/>' for a in (22, l - 46))
    return (f'<g transform="translate({x},{y}) scale({t})"><rect y="{-h}" width="{l}" height="{h}" fill="{mur}"/>'
            f'<rect x="{l * .5}" y="{-h}" width="{l * .5}" height="{h}" fill="#1B2A23" opacity=".07"/>'
            f'<rect x="{l - 42}" y="{-h - 72}" width="20" height="50" fill="#B5674D"/>'
            f'<path d="M-14,{-h} L{l * .18},{-h - 62} L{l * .82},{-h - 62} L{l + 14},{-h} Z" fill="{toit}"/>{fen}'
            f'<rect x="{l / 2 - 13}" y="-46" width="26" height="46" rx="3" fill="#2F6B4F"/></g>')


def nuage(x, y, t, o=.9):
    return f'<g transform="translate({x},{y}) scale({t})" fill="#FFFFFF" opacity="{o}"><rect x="-150" y="-34" width="300" height="68" rx="34"/><circle cx="-50" cy="-40" r="58"/><circle cx="38" cy="-56" r="74"/></g>'


# Une seule rivière d'un bord à l'autre, comme dans l'icône : la pointe du repère la touche au milieu.
RIVE = "M-80,1190 C260,1090 560,1300 960,1200 C1340,1105 1560,1080 1920,1150 C2280,1220 2560,1290 2920,1180 C3260,1080 3560,1210 3920,1130"
arbres_loin = "".join(arbre(x, y, t, c) for x, y, t, c in [
    (90, 1015, .9, "#5E9A78"), (190, 1010, 1.15, "#4F8C6A"), (985, 985, .8, "#5E9A78"), (1070, 988, 1.05, "#4F8C6A"),
    (1165, 990, .75, "#5E9A78"), (2640, 1000, .85, "#5E9A78"), (2735, 1004, 1.1, "#4F8C6A"), (3490, 1000, 1.2, "#4F8C6A"),
    (3600, 1005, .9, "#5E9A78"), (3745, 1000, 1.1, "#4F8C6A")])
arbres_pres = "".join(arbre(x, y, t, c) for x, y, t, c in [
    (170, 1500, 2.0, "#3F8160"), (420, 1570, 1.5, "#4F8C6A"), (3400, 1550, 1.6, "#4F8C6A"), (3660, 1500, 2.1, "#3F8160")])
village = (maison(300, 1030, 1.25) + maison(520, 1035, 1.05, "#EAD9BD") + maison(700, 1025, 1.35, "#F6F3EC", "#8A4F3D")
           + maison(2850, 1035, 1.2, "#EAD9BD", "#8A4F3D") + maison(3065, 1030, 1.4) + maison(3305, 1035, 1.05, "#EAD9BD"))
velo = ('<g transform="translate(2510,1448)" fill="none" stroke="#F6F3EC" stroke-width="11" stroke-linecap="round" stroke-linejoin="round">'
        '<circle cx="-72" cy="0" r="50"/><circle cx="84" cy="0" r="50"/><path d="M-72,0 L-34,-74 L50,-74 L84,0 M-34,-74 L6,0 L50,-74 M6,0 L-72,0 M-34,-74 L-44,-98 M-64,-98 L-24,-98 M50,-74 L42,-106 L72,-112"/></g>')
bus = ('<g transform="translate(1010,1500)"><rect x="0" y="-150" width="390" height="128" rx="26" fill="#F2C94C"/>'
       + "".join(f'<rect x="{x}" y="-130" width="66" height="52" rx="8" fill="#24453A"/>' for x in (24, 102, 180, 258))
       + '<path d="M336,-130 H364 Q372,-130 372,-122 V-78 H336 Z" fill="#24453A"/><rect x="0" y="-58" width="390" height="10" fill="#F6F3EC"/>'
       + "".join(f'<circle cx="{x}" cy="-20" r="28" fill="#1B2A23"/><circle cx="{x}" cy="-20" r="11" fill="#F6F3EC"/>' for x in (86, 304)) + '</g>')
# Le repère de l'icône (108 x 108), agrandi ; sa pointe est à (54, 77).
E = 10.4
repere = (f'<ellipse cx="1920" cy="1138" rx="120" ry="20" fill="#1B2A23" opacity=".28"/>'
          f'<g transform="translate({1920 - 54 * E},{1138 - 77 * E}) scale({E})">'
          '<path d="M54,77 C47.5,67.5 35.5,59 35.5,42.5 A18.5,18.5 0 1 1 72.5,42.5 C72.5,59 60.5,67.5 54,77 Z" fill="#F6F3EC"/>'
          '<path d="M54,77 C60.5,67.5 72.5,59 72.5,42.5 A18.5,18.5 0 0 0 54,24 C64,27 68,35 67,44 C65.6,57 58,67 54,77 Z" fill="#2F6B4F" opacity=".12"/>'
          '<circle cx="54" cy="42.5" r="7.5" fill="#F2C94C"/></g>')
cadre = '<rect x="1097" y="493" width="1646" height="661" fill="none" stroke="red" stroke-width="6"/>' if "--reperes" in sys.argv else ""

svg = f'''<svg xmlns="http://www.w3.org/2000/svg" width="{L}" height="{H}" viewBox="0 0 {L} {H}">
<defs>
<linearGradient id="ciel" x2="0" y2="1"><stop offset="0" stop-color="#4E9ACB"/><stop offset=".62" stop-color="#A9D5EA"/></linearGradient>
<radialGradient id="halo"><stop offset="0" stop-color="#E6F4FA" stop-opacity=".5"/><stop offset="1" stop-color="#E6F4FA" stop-opacity="0"/></radialGradient>
</defs>
<rect width="{L}" height="{H}" fill="url(#ciel)"/>
<circle cx="1920" cy="740" r="820" fill="url(#halo)"/>
{nuage(560, 380, 1.5)}{nuage(3260, 300, 1.8)}{nuage(1130, 210, 1, .7)}{nuage(2560, 250, .9, .7)}
<path d="M0,860 C420,700 820,790 1240,850 C1700,915 2100,760 2620,800 C3120,840 3480,720 3840,800 V{H} H0 Z" fill="#A9CDB0"/>
<path d="M0,960 C520,860 1020,930 1500,960 C2060,995 2580,900 3140,930 C3440,946 3660,920 3840,935 V{H} H0 Z" fill="#7FB28F"/>
{arbres_loin}{village}
<path d="M-80,1035 H3920 V{H} H-80 Z" fill="#6AA47F"/>
<path d="{RIVE} V{H + 90} H-80 Z" fill="#2F6B4F"/>
<path d="{RIVE}" fill="none" stroke="#5AA7D9" stroke-width="150"/>
<path d="{RIVE}" transform="translate(0,-26)" fill="none" stroke="#BFE0F2" stroke-width="9" stroke-linecap="round" stroke-dasharray="190 260 90 340" opacity=".75"/>
<path d="{RIVE}" transform="translate(60,24)" fill="none" stroke="#BFE0F2" stroke-width="7" stroke-linecap="round" stroke-dasharray="120 380" opacity=".55"/>
<path d="M-80,1520 C700,1490 1500,1530 2200,1505 C2900,1480 3400,1530 3920,1500" fill="none" stroke="#24543E" stroke-width="54"/>
{bus}{velo}{arbres_pres}{repere}{cadre}</svg>'''

sortie = Path(tempfile.gettempdir()) / "entete-reperes.png" if cadre else ICI / "entete-3840x1646.png"
with tempfile.TemporaryDirectory() as tmp:
    page, brut = Path(tmp) / "e.html", Path(tmp) / "e.png"
    page.write_text(f'<!doctype html><meta charset="utf-8"><style>html,body{{margin:0;overflow:hidden}}svg{{display:block}}</style>{svg}')
    subprocess.run(["google-chrome", "--headless=new", "--disable-gpu", "--hide-scrollbars", f"--window-size={L},{H}",
                    f"--screenshot={brut}", page.as_uri()], check=True, capture_output=True)
    Image.open(brut).convert("RGB").save(sortie, optimize=True)
print(sortie)

#!/usr/bin/env python3
"""Seafox's icon (a fox curled around a globe of sea) -> every place Firefox's logo appears in Fenix's resources.
Run on the box after changing the art: imgpy branding/make.py; commit branding/out. rebrand.sh copies it over upstream in CI.
Image sizes match upstream's, so layouts don't shift."""
import io, pathlib, shutil, subprocess, tempfile
from PIL import Image
OUT = pathlib.Path(__file__).parent / 'out'
import math
# Seafox (Ari, #browser 6754/6756: "keeping the Firefox connection with Keel's nautical flavor", "more like the sea and more like
# Firefox please. Sea foam would be a cool element"): an orange fox curled around a globe of sea, its tail tip breaking into foam.
FOX, FOXLIGHT, SEA, SEAMID, SEALIGHT, FOAM, BG = '#FF6B2C', '#FFA33A', '#0B3C7D', '#1769C2', '#3FA4E8', '#FFFFFF', '#C9E9F2'
PURPLE, PALE, DEEP = SEA, FOAM, '#06213F'   # wordmark colours (normal, private) and the dark background they're checked on
DY = 2   # the whole drawing, nudged down to centre it optically
def P(pts): return 'M' + 'L'.join(f'{x:.2f},{y:.2f}' for x, y in pts) + 'Z'
def pol(cx, cy, r, a): return (cx + r * math.cos(math.radians(a)), cy - r * math.sin(math.radians(a)))
def circle(cx, cy, r, n=96): return [pol(cx, cy, r, 360 * i / n) for i in range(n)]
GX, GY, GR = 54, 60 + DY, 22          # the sea globe
def ingl(x, y): return (x - GX) ** 2 + (y - GY) ** 2 < GR ** 2
def band(top, thick=None):
    """The part of the globe below the curve y=top(x) (or a strip `thick` deep under it)."""
    xs = [GX - GR + 2 * GR * i / 160 for i in range(161)]; up, lo = [], []
    for x in xs:
        h = math.sqrt(max(GR ** 2 - (x - GX) ** 2, 0)); t = max(top(x), GY - h); bt = GY + h
        if thick is not None: bt = min(bt, top(x) + thick)
        if t < bt: up.append((x, t)); lo.append((x, bt))
    return P(up + lo[::-1]) if up else ''
def wave(y0, amp, k, ph): return lambda x: y0 + amp * math.sin(k * x + ph)
W1, W2, W3 = wave(GY - 8, 2.2, .32, 0), wave(GY + 2, 2, .3, 1.7), wave(GY + 11, 1.8, .34, 3.1)
# The body and tail curl round the globe counter-clockwise from the head (top right) over the top and down the left,
# thinning to a tail tip at the bottom that breaks into sea foam.
A0, A1, FOAMFROM = 40, 292, 238
def width(a): return 9.5 * (1 - (a - A0) / (A1 - A0)) ** .7 + 1.5
def crescent(a0, a1, frac=1.0):
    n = 80; ang = [a0 + (a1 - a0) * i / n for i in range(n + 1)]
    return P([pol(GX, GY, GR + frac * width(a), a) for a in ang] + [pol(GX, GY, GR - 3, a) for a in ang[::-1]])
CURL, INNER, TAIL = crescent(A0, FOAMFROM + 2), crescent(A0, FOAMFROM + 2, .45), crescent(FOAMFROM, A1)
BUBBLES = ''.join(P(circle(x, y, r, 24)) for x, y, r in [(67, 85 + DY, 2.2), (72.5, 82 + DY, 1.6), (63, 89 + DY, 1.4), (76.5, 85.5 + DY, 1.1)])
# The head: a fox face looking out at the top right, over the globe's edge.
HX, HY, HS = 71, 36 + DY, .5
def head(d):
    out, num = [], ''
    toks = __import__('re').findall(r'[A-Za-z]|-?[0-9.]+', d); xy = []
    for t in toks:
        if t.isalpha(): out.append(t)
        else: xy.append(float(t))
        if len(xy) == 2: out.append(f'{HX + (xy[0] - 54) * HS:.2f},{HY + (xy[1] - 44) * HS:.2f}'); xy = []
    return ''.join(o if o.isalpha() else (o if out[i - 1].isalpha() else ' ' + o) for i, o in enumerate(out))
HEAD = head('M32,20L44,32Q54,29 64,32L76,20L79,46L54,68L29,46Z')
MASK = head('M30,47Q42,45 50,54L54,60L58,54Q66,45 78,47L54,68Z')
NOSE = head('M50.5,64L57.5,64L54,68.5Z')
EARS = head('M35,25L42,32L37,36ZM73,25L66,32L71,36Z')
EYES = ''.join(P(circle(HX + (x - 54) * HS, HY + (42 - 44) * HS, 1.5, 24)) for x in (44, 64))
GLOBE = P(circle(GX, GY, GR))
def shapes():
    return [(FOX, CURL), (FOXLIGHT, INNER), (FOAM, TAIL), (FOAM, BUBBLES),
            (SEA, GLOBE), (SEAMID, band(W1)), (SEALIGHT, band(W2)), (SEAMID, band(W3)),
            (FOAM, band(W1, 1.6)), (FOAM, band(W2, 1.6)), (FOAM, band(W3, 1.4)),
            (FOX, HEAD), ('#C2410C', EARS), (FOAM, MASK), (DEEP, EYES), (DEEP, NOSE)]
SILHOUETTE = [CURL, TAIL, GLOBE, BUBBLES, HEAD]
def svg(sh, w=108, h=108, box='0 0 108 108', bg='', extra=''):
    p = ''.join(f'<path fill="{c}" fill-rule="evenodd" d="{d}"/>' for c, d in sh if c)
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="{box}">{bg}{p}{extra}</svg>'
def vector(sh, size=108, vp=108, dx=0, dy=0):
    p = ''.join(f'\n        <path android:fillColor="{c}" android:fillType="evenOdd" android:pathData="{d}"/>' for c, d in sh if c)
    return ('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp" android:height="{size}dp" android:viewportWidth="{vp}" android:viewportHeight="{vp}">\n'
            f'    <group android:translateX="{dx}" android:translateY="{dy}">{p}\n    </group>\n</vector>\n')
BADGE = 'M34,18L74,18A16,16 0,0 1,90 34L90,74A16,16 0,0 1,74 90L34,90A16,16 0,0 1,18 74L18,34A16,16 0,0 1,34 18Z'
def render(s, w, h):
    with tempfile.TemporaryDirectory() as t:
        t = pathlib.Path(t); (t/'a.svg').write_text(s)
        subprocess.run(['rsvg-convert', '-w', str(w), '-h', str(h), '-o', str(t/'a.png'), str(t/'a.svg')], check=True)
        return Image.open(io.BytesIO((t/'a.png').read_bytes())).convert('RGBA')
def webp(s, path, w, h):
    path = OUT / path; path.parent.mkdir(parents=True, exist_ok=True); render(s, w, h).save(path, 'WEBP', lossless=True)
def xml(path, text):
    path = OUT / path; path.parent.mkdir(parents=True, exist_ok=True); path.write_text(text)
shutil.rmtree(OUT, ignore_errors=True)
full = shapes()
# In the app the logo sits on light, dark and private backgrounds alike, so it carries its own.
badge = [(BG, BADGE)] + shapes()
# One-colour uses (themed icon, status bar, splash): the silhouette.
def traced(svgtext, k=8):
    """Render a black-and-white drawing and trace its white parts back into one even-odd path (holes and all)."""
    import numpy, contourpy
    a = numpy.asarray(render(svgtext, 108 * k, 108 * k).convert('L'), dtype=float) / 255
    a = numpy.pad(a, 1)
    def rdp(pts, eps):
        if len(pts) < 3: return pts
        (x0, y0), (x1, y1) = pts[0], pts[-1]; dx, dy = x1 - x0, y1 - y0; n = math.hypot(dx, dy) or 1e-9
        d = [abs(dy * (x - x0) - dx * (y - y0)) / n for x, y in pts]; i = max(range(len(d)), key=d.__getitem__)
        return rdp(pts[:i + 1], eps)[:-1] + rdp(pts[i:], eps) if d[i] > eps else [pts[0], pts[-1]]
    out = []
    for line in contourpy.contour_generator(z=a).lines(.5):
        pts = [((x - 1) / k, (y - 1) / k) for x, y in line]
        half = len(pts) // 2; pts = rdp(pts[:half + 1], .06)[:-1] + rdp(pts[half:], .06)
        if len(pts) > 2: out.append(P(pts))
    return ''.join(out)
# One-colour uses (themed icon, splash, status bar): the drawing in one colour, its parts set apart by thin gaps,
# with the waves, eyes and nose cut out, so it still reads as a fox and a sea.
CUT = 1.7
MONO = traced(svg([('#fff', CURL), ('#fff', TAIL), ('#fff', BUBBLES), ('#fff', GLOBE)], bg='<rect width="108" height="108" fill="#000"/>',
                  extra=f'<circle cx="{GX}" cy="{GY}" r="{GR + CUT / 2}" fill="none" stroke="#000" stroke-width="{CUT}"/>'
                        + ''.join(f'<path fill="#000" d="{band(w, t)}"/>' for w, t in ((W1, 1.8), (W2, 1.8), (W3, 1.6)))
                        + f'<path d="{HEAD}" fill="#000" stroke="#000" stroke-width="{2 * CUT}" stroke-linejoin="round"/>'
                        + f'<path d="{HEAD}" fill="#fff"/><path d="{EYES}{NOSE}" fill="#000"/>'
                        + f'<path d="{MASK}" fill="none" stroke="#000" stroke-width="1" stroke-linejoin="round"/>'))
mono = [('#FFFFFFFF', MONO)]
D = 'main/res/drawable/'
xml('release/res/drawable/ic_launcher_foreground.xml', vector(full))
xml(D + 'ic_launcher_foreground.xml', vector(full))
xml(D + 'ic_launcher_monochrome.xml', vector(mono))
xml(D + 'ic_splash_logo.xml', vector([('@color/fx_mobile_tertiary', d) for _, d in mono]))
xml(D + 'ic_firefox.xml', vector(badge, vp=72, dx=-18, dy=-18))
xml(D + 'ic_status_logo.xml', vector([('@android:color/white', d) for _, d in mono], size=24, vp=62, dx=-23, dy=-24))
for dens, px in dict(mdpi=48, hdpi=76, xhdpi=96, xxhdpi=144, xxxhdpi=192).items():
    box = '18 18 72 72'   # what a launcher shows of the adaptive icon
    webp(svg(full, box=box, bg=f'<rect x="18" y="18" width="72" height="72" rx="16" fill="{BG}"/>'), f'release/res/mipmap-{dens}/ic_launcher.webp', px, px)
    webp(svg(full, box=box, bg=f'<defs><clipPath id="c"><circle cx="54" cy="54" r="36"/></clipPath></defs><circle cx="54" cy="54" r="36" fill="{BG}"/>').replace('<path', '<path clip-path="url(#c)"'), f'release/res/mipmap-{dens}/ic_launcher_round.webp', px, px)
def text(c, x, y, size): return f'<text x="{x}" y="{y}" font-family="Noto Sans" font-weight="bold" font-size="{size}" fill="{c}" textLength="{size*3.3}" lengthAdjust="spacingAndGlyphs">Seafox</text>'
for name, c in (('normal', PURPLE), ('private', PALE)):
    for dens, (w, h) in dict(mdpi=(277,80), hdpi=(414,120), xhdpi=(552,160), xxhdpi=(828,239), xxxhdpi=(1103,319)).items():
        webp(svg(badge, 277, 80, '18 18 249.3 72', extra=text(c, 101, 65, 33)), f'release/res/drawable-{dens}/ic_logo_wordmark_{name}.webp', w, h)
    webp(svg([], 419, 93, '0 0 419 93', extra=text(c, 4, 72, 82)), f'release/res/drawable-nodpi/ic_wordmark_text_{name}.webp', 419, 93)
webp(svg(badge, box='18 18 72 72'), 'release/res/drawable-nodpi/ic_wordmark_logo.webp', 160, 160)
for dens, (w, h) in dict(mdpi=(338,60), hdpi=(507,90), xhdpi=(676,120), xxhdpi=(1014,180)).items():
    s = svg([], 338, 60, '0 0 338 60', bg='<rect width="338" height="60" rx="30" fill="#F9F9FB"/>',
            extra='<g transform="translate(8,8) scale(0.611) translate(-18,-18)">' + ''.join(f'<path fill="{c}" d="{d}"/>' for c, d in badge) + '</g><text x="70" y="36" font-family="Noto Sans" font-size="16" fill="#5B5B66">Search the web</text>')
    webp(s, f'release/res/drawable-{dens}/fenix_search_widget.webp', w, h)
# Play listing icon (512, full bleed; Play rounds it)
render(svg(full, box='18 18 72 72', bg=f'<rect x="18" y="18" width="72" height="72" fill="{BG}"/>'), 512, 512).save(OUT.parent / 'play-icon-512.png')
# contact sheet for a look
sheet = Image.new('RGBA', (1500, 760), '#808080')
def put(p, x, y, bg=None, scale=1):
    i = Image.open(p).convert('RGBA'); i = i.resize((int(i.width*scale), int(i.height*scale)))
    if bg: sheet.paste(bg, (x, y, x+i.width, y+i.height))
    sheet.alpha_composite(i, (x, y))
R = OUT / 'release/res'
put(OUT.parent/'play-icon-512.png', 20, 20, scale=.6); put(R/'mipmap-xxxhdpi/ic_launcher.webp', 350, 20); put(R/'mipmap-xxxhdpi/ic_launcher_round.webp', 560, 20); put(R/'mipmap-mdpi/ic_launcher.webp', 780, 20)
put(R/'drawable-xxhdpi/ic_logo_wordmark_normal.webp', 350, 230, '#ffffff', .8); put(R/'drawable-xxhdpi/ic_logo_wordmark_private.webp', 350, 440, DEEP, .8)
put(R/'drawable-nodpi/ic_wordmark_logo.webp', 1050, 230, '#1C1B22'); put(R/'drawable-nodpi/ic_wordmark_text_normal.webp', 1050, 420, '#ffffff'); put(R/'drawable-xhdpi/fenix_search_widget.webp', 20, 630)
sheet.alpha_composite(render(svg([('#000000', d) for _, d in mono], bg='<rect width="108" height="108" fill="#DDD"/>'), 160, 160), (1050, 540))
sheet.convert('RGB').save('/tmp/claude-0/s/154085165332/scratchpad/sheet.png')

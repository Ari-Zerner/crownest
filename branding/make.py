#!/usr/bin/env python3
"""CrowNest's icon (a crow in a ship's crow's nest) -> every place Firefox's logo appears in Fenix's resources.
Run on the box after changing the art: imgpy branding/make.py; commit branding/out. rebrand.sh copies it over upstream in CI.
Image sizes match upstream's, so layouts don't shift."""
import io, pathlib, shutil, subprocess, tempfile
from PIL import Image
OUT = pathlib.Path(__file__).parent / 'out'
PURPLE, LAV, PALE, DEEP = '#590896', '#CBB2E6', '#F7F1FC', '#21033C'
# 108x108 adaptive-icon canvas; everything that matters sits in the central 66.
CROW = 'M39,56C37,42 41,27 52,26C58,25.5 62.5,28.5 64,33L76,37.5L63.5,40.5C64,46 63.5,51 65,56Z'
EYE = 'M57.2,31.2a2.1,2.1 0,1 0,0.01 0Z'
RIM = 'M33,53L75,53A2.5,2.5 0,0 1,75 58L33,58A2.5,2.5 0,0 1,33 53Z'
TUBS = ['M35.5,60.5L44.5,60.5L46,74L39,74Z', 'M47.5,60.5L60.5,60.5L59.5,74L48.5,74Z', 'M63.5,60.5L72.5,60.5L69,74L62,74Z']
MAST = 'M51,76.5L57,76.5L57,108L51,108Z'
MASTS = 'M51,76.5L57,76.5L57,84L51,84Z'   # short mast for free-standing uses
def shapes(crow, eye, nest, mast=MAST):
    return [(crow, CROW), (eye, EYE), (nest, RIM)] + [(nest, t) for t in TUBS] + [(nest, mast)]
def svg(sh, w=108, h=108, box='0 0 108 108', bg='', extra=''):
    p = ''.join(f'<path fill="{c}" fill-rule="evenodd" d="{d}"/>' for c, d in sh if c)
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="{box}">{bg}{p}{extra}</svg>'
def vector(sh, size=108, vp=108, dx=0, dy=0):
    p = ''.join(f'\n        <path android:fillColor="{c}" android:fillType="evenOdd" android:pathData="{d}"/>' for c, d in sh if c)
    return ('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp" android:height="{size}dp" android:viewportWidth="{vp}" android:viewportHeight="{vp}">\n'
            f'    <group android:translateX="{dx}" android:translateY="{dy}">{p}\n    </group>\n</vector>\n')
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
BG = LAV
full = shapes(DEEP, LAV, PURPLE)
on_light, on_dark = shapes(DEEP, PALE, PURPLE, MASTS), shapes(PALE, DEEP, LAV, MASTS)
# A hole for the eye, so one-colour uses work on any background.
mono = [('#FFFFFFFF', CROW[:-1] + 'ZM57.2,31.2a2.1,2.1 0,1 1,-0.01 0Z')] + [('#FFFFFFFF', d) for d in [RIM, *TUBS]]
D = 'main/res/drawable/'
xml('release/res/drawable/ic_launcher_foreground.xml', vector(full))
xml(D + 'ic_launcher_foreground.xml', vector(full))
xml(D + 'ic_launcher_monochrome.xml', vector(mono + [('#FFFFFFFF', MAST)]))
xml(D + 'ic_splash_logo.xml', vector([('@color/fx_mobile_tertiary', d) for _, d in mono + [('', MASTS)]]))
xml(D + 'ic_firefox.xml', vector(on_light, vp=62, dx=-23, dy=-24))
xml(D + 'ic_status_logo.xml', vector([('@android:color/white', d) for _, d in mono + [('', MASTS)]], size=24, vp=62, dx=-23, dy=-24))
for dens, px in dict(mdpi=48, hdpi=76, xhdpi=96, xxhdpi=144, xxxhdpi=192).items():
    box = '18 18 72 72'   # what a launcher shows of the adaptive icon
    webp(svg(full, box=box, bg=f'<rect x="18" y="18" width="72" height="72" rx="16" fill="{BG}"/>'), f'release/res/mipmap-{dens}/ic_launcher.webp', px, px)
    webp(svg(full, box=box, bg=f'<defs><clipPath id="c"><circle cx="54" cy="54" r="36"/></clipPath></defs><circle cx="54" cy="54" r="36" fill="{BG}"/>').replace('<path', '<path clip-path="url(#c)"'), f'release/res/mipmap-{dens}/ic_launcher_round.webp', px, px)
def text(c, x, y, size): return f'<text x="{x}" y="{y}" font-family="Noto Sans" font-weight="bold" font-size="{size}" fill="{c}" textLength="{size*4.5}" lengthAdjust="spacingAndGlyphs">CrowNest</text>'
for name, sh, c in (('normal', on_light, PURPLE), ('private', on_dark, PALE)):
    for dens, (w, h) in dict(mdpi=(277,80), hdpi=(414,120), xhdpi=(552,160), xxhdpi=(828,239), xxxhdpi=(1103,319)).items():
        webp(svg(sh, 277, 80, '23 24 214.67 62', extra=text(c, 86, 64, 31)), f'release/res/drawable-{dens}/ic_logo_wordmark_{name}.webp', w, h)
    webp(svg([], 419, 93, '0 0 419 93', extra=text(c, 4, 72, 82)), f'release/res/drawable-nodpi/ic_wordmark_text_{name}.webp', 419, 93)
webp(svg(on_light, box='24 24 60.06 62'), 'release/res/drawable-nodpi/ic_wordmark_logo.webp', 155, 160)
for dens, (w, h) in dict(mdpi=(338,60), hdpi=(507,90), xhdpi=(676,120), xxhdpi=(1014,180)).items():
    s = svg([], 338, 60, '0 0 338 60', bg='<rect width="338" height="60" rx="30" fill="#F9F9FB"/>',
            extra='<g transform="translate(14,8) scale(0.7) translate(-23,-24)">' + ''.join(f'<path fill="{c}" d="{d}"/>' for c, d in on_light) + '</g><text x="70" y="36" font-family="Noto Sans" font-size="16" fill="#5B5B66">Search the web</text>')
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
put(R/'drawable-nodpi/ic_wordmark_logo.webp', 1050, 230, '#ffffff'); put(R/'drawable-nodpi/ic_wordmark_text_normal.webp', 1050, 420, '#ffffff'); put(R/'drawable-xhdpi/fenix_search_widget.webp', 20, 630)
sheet.alpha_composite(render(svg([('#000000', d) for _, d in mono], bg='<rect width="108" height="108" fill="#DDD"/>'), 160, 160), (1050, 540))
sheet.convert('RGB').save('/tmp/claude-0/s/154085165332/scratchpad/sheet.png')

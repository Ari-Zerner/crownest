#!/usr/bin/env python3
"""Seafox's icon (a fox's head above a wave) -> every place Firefox's logo appears in Fenix's resources.
Run on the box after changing the art: imgpy branding/make.py; commit branding/out. rebrand.sh copies it over upstream in CI.
Image sizes match upstream's, so layouts don't shift."""
import io, pathlib, shutil, subprocess, tempfile
from PIL import Image
OUT = pathlib.Path(__file__).parent / 'out'
PURPLE, LAV, PALE, DEEP = '#590896', '#CBB2E6', '#F7F1FC', '#21033C'
# 108x108 adaptive-icon canvas; everything that matters sits in the central 66.
# Seafox (Ari, #browser 6754: "keeping the Firefox connection with Keel's nautical flavor. Icon to match"): a fox's head above a wave.
HEAD = 'M32,20L44,32Q54,29 64,32L76,20L79,46L54,68L29,46Z'
MASK = 'M30,47Q42,45 50,54L54,60L58,54Q66,45 78,47L54,68Z'
NOSE = 'M50.5,64L57.5,64L54,68.5Z'
EYES = 'M41.4,42a2.6,2.6 0 1 0 5.2,0a2.6,2.6 0 1 0 -5.2,0ZM61.4,42a2.6,2.6 0 1 0 5.2,0a2.6,2.6 0 1 0 -5.2,0Z'
EARS = 'M35,25L42,32L37,36ZM73,25L66,32L71,36Z'
WAVE = 'M0,74Q9,68 18,74T36,74T54,74T72,74T90,74T108,74L108,108L0,108Z'
WAVEB = 'M18,74Q27,68 36,74T54,74T72,74T90,74A16,16 0,0 1 74,90L34,90A16,16 0,0 1 18,74Z'   # inside the badge
WAVES = 'M24,76Q31.5,71 39,76T54,76T69,76T84,76L84,82L24,82Z'   # short wave for free-standing uses
def shapes(fox, face, deep, wave=WAVE):
    return [(fox, HEAD), (face, EARS), (face, MASK), (deep, EYES), (deep, NOSE), (deep, wave)]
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
BG = LAV
full = shapes(PURPLE, PALE, DEEP)
# In the app the logo sits on light, dark and private backgrounds alike, so it carries its own.
badge = [(BG, BADGE)] + shapes(PURPLE, PALE, DEEP, WAVEB)
# Holes for the eyes, so one-colour uses work on any background.
mono = [('#FFFFFFFF', HEAD + EYES)]
D = 'main/res/drawable/'
xml('release/res/drawable/ic_launcher_foreground.xml', vector(full))
xml(D + 'ic_launcher_foreground.xml', vector(full))
xml(D + 'ic_launcher_monochrome.xml', vector(mono + [('#FFFFFFFF', WAVE)]))
xml(D + 'ic_splash_logo.xml', vector([('@color/fx_mobile_tertiary', d) for _, d in mono + [('', WAVES)]]))
xml(D + 'ic_firefox.xml', vector(badge, vp=72, dx=-18, dy=-18))
xml(D + 'ic_status_logo.xml', vector([('@android:color/white', d) for _, d in mono + [('', WAVES)]], size=24, vp=62, dx=-23, dy=-24))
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

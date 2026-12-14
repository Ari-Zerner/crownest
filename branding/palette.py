#!/usr/bin/env python3
"""Seafox's colours: Firefox's violet ramps turned to sea foam, and its purple ramp to deep ocean blue (Ari, #browser 6927:
"Can we give the browser a nice consistent sea foam color palette rather than purple? I love purple but I'm getting tired of
having it undifferentiated for every app").

Each colour keeps its OKLCH lightness and chroma, so every contrast Firefox's designers tuned stays as it was; only the hue moves
(chroma is lowered just enough to stay inside sRGB). Alpha variants keep their alpha.

  palette.py apply DIR...   rewrite the Violet*/Purple* colours in Firefox's colour files under DIR (rebrand.sh)
  palette.py show OUT.png   a sheet of old vs new ramps and the three app themes, for a preview
"""
import math, re, sys, pathlib

SEA = 190      # sea foam: between the icon's tile (#C9E9F2) and green sea foam
OCEAN = 255    # deep ocean blue, for what Firefox marks purple (private browsing)


def to_lin(c):
    c /= 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def from_lin(c):
    c = 12.92 * c if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055
    return c * 255


def oklch(rgb):
    r, g, b = (to_lin(x) for x in rgb)
    l = (0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b) ** (1 / 3)
    m = (0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b) ** (1 / 3)
    s = (0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b) ** (1 / 3)
    L = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    A = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    B = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    return L, math.hypot(A, B), math.degrees(math.atan2(B, A)) % 360


def rgb(L, C, H):
    A, B = C * math.cos(math.radians(H)), C * math.sin(math.radians(H))
    l = (L + 0.3963377774 * A + 0.2158037573 * B) ** 3
    m = (L - 0.1055613458 * A - 0.0638541728 * B) ** 3
    s = (L - 0.0894841775 * A - 1.2914855480 * B) ** 3
    out = (4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
           -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
           -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
    return out


def turn(hex6, hue, soften=1.0):
    L, C, _ = oklch(tuple(int(hex6[i:i + 2], 16) for i in (0, 2, 4)))
    C *= soften
    while True:
        lin = rgb(L, C, hue)
        if all(-1e-4 <= x <= 1 + 1e-4 for x in lin) or C < 1e-3:
            break
        C *= 0.97
    return ''.join(f'{round(min(255, max(0, from_lin(min(1, max(0, x)))))):02X}' for x in lin)


def hue_for(name):
    return OCEAN if 'Purple' in name else SEA


GREY = 0.55    # Firefox's "violet desaturated" greys: teal reads stronger than violet at equal chroma, so soften them


def soften_for(name):
    return GREY if 'Desaturated' in name else 1.0


NAMES = re.compile(r'(Violet|Purple)')
XML = re.compile(r'(<color name="[^"]*(?:Violet|Purple)[^"]*">#)([0-9a-fA-F]{2})([0-9a-fA-F]{6})(</color>)')
KT = re.compile(r'(val \w*(?:Violet|Purple)\w* = Color\(0x)([0-9a-fA-F]{2})([0-9a-fA-F]{6})(\))')


def apply(paths):
    changed = 0
    for root in paths:
        for f in [*pathlib.Path(root).rglob('nova_colors.xml'), *pathlib.Path(root).rglob('photon_colors.xml'),
                  *pathlib.Path(root).rglob('NovaColors.kt'), *pathlib.Path(root).rglob('PhotonColors.kt')]:
            if '/build/' in str(f):
                continue
            s = f.read_text()
            def sub(m):
                name = m.group(1)
                return m.group(1) + m.group(2) + turn(m.group(3), hue_for(name), soften_for(name)) + m.group(4)
            t, n1 = XML.subn(sub, s)
            t, n2 = KT.subn(sub, t)
            if n1 + n2:
                f.write_text(t)
                changed += n1 + n2
    if changed < 100:
        sys.exit(f'palette: only {changed} colours changed; Firefox moved its colour files?')
    print(f'palette: {changed} colours turned to sea foam / ocean')


def show(out):
    from PIL import Image, ImageDraw, ImageFont
    nova = ['F5ECFF', 'E5D6FF', 'CDB7FF', 'B393FF', '956EFF', '764EDD', '5939A8', '3E2976', '271C48', '161423']
    desat = ['F2F0F8', 'E2DCF2', 'CAC1E4', 'B0A3D2', '9484BD', '75669F', '584A7D', '3E315F', '281D44', '180E30']
    purple = ['F7E2FF', 'F6B8FF', 'F68FFF', 'F770FF', 'D74CF0', 'B833E1', '952BB9', '722291', '4E1A69', '2B1141']
    W, S = 1100, 60
    img = Image.new('RGB', (W, 950), '#FFFFFF')
    d = ImageDraw.Draw(img)
    try:
        font = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', 22)
        big = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 26)
    except OSError:
        font = big = ImageFont.load_default()
    y = 20
    for title, ramp, hue, soft in (('Accent (Firefox violet)', nova, SEA, 1), ('Text and tints (violet grey)', desat, SEA, GREY),
                             ('Private browsing (Firefox purple)', purple, OCEAN, 1)):
        d.text((20, y), title, fill='#222', font=big); y += 36
        for row, f in ((0, lambda h: h), (1, lambda h: turn(h, hue, soft))):
            for i, h in enumerate(ramp):
                d.rectangle([20 + i * (S + 8), y, 20 + i * (S + 8) + S, y + S], fill='#' + f(h))
            d.text((20 + 10 * (S + 8) + 10, y + 18), 'before' if row == 0 else 'Seafox', fill='#444', font=font)
            y += S + 8
        y += 20
    t = lambda h: '#' + turn(h, SEA)
    g = lambda h: '#' + turn(h, SEA, GREY)
    o = lambda h: '#' + turn(h, OCEAN)
    themes = (('Light', '#F9F9FB', t('3E2976'), '#FFFFFF', t('CDB7FF'), g('180E30')),
              ('Dark', '#2B2A33', t('CDB7FF'), t('3E2976'), t('5939A8'), g('F2F0F8')),
              ('Private', g('180E30'), t('CDB7FF'), t('3E2976'), t('5939A8'), g('F2F0F8')))
    x = 20
    for name, bg, primary, onprimary, container, text in themes:
        d.rounded_rectangle([x, y, x + 340, y + 330], 24, fill=bg, outline='#BBB')
        d.text((x + 24, y + 20), name, fill=text, font=big)
        d.rounded_rectangle([x + 24, y + 70, x + 316, y + 120], 25, fill=container)
        d.text((x + 44, y + 82), 'Search or enter address', fill=text, font=font)
        d.rounded_rectangle([x + 24, y + 140, x + 200, y + 190], 25, fill=primary)
        d.text((x + 52, y + 152), 'Continue', fill=onprimary, font=font)
        d.ellipse([x + 24, y + 214, x + 64, y + 254], fill=primary)
        d.text((x + 80, y + 222), 'Switch on', fill=text, font=font)
        d.text((x + 24, y + 274), 'Body text sits here.', fill=text, font=font)
        x += 360
    img.save(out)


if __name__ == '__main__':
    if sys.argv[1:2] == ['apply']:
        apply(sys.argv[2:])
    elif sys.argv[1:2] == ['show']:
        show(sys.argv[2])
    else:
        sys.exit(__doc__)

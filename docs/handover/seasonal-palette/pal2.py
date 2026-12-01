import math, sys, json
from PIL import Image, ImageDraw, ImageFont


def s2l(c):
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def l2s(c):
    return 12.92 * c if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055


def rgb2lab(h):
    r, g, b = [s2l(int(h[i:i + 2], 16) / 255) for i in (0, 2, 4)]
    l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
    m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
    s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
    l, m, s = l ** (1 / 3), m ** (1 / 3), s ** (1 / 3)
    return (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)


def lab2lin(L, a, b):
    l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3
    m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3
    s = (L - 0.0894841775 * a - 1.2914855480 * b) ** 3
    return (4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)


def hexof(L, a, b):
    return ''.join('%02X' % round(255 * min(1, max(0, l2s(min(1, max(0, c)))))) for c in lab2lin(L, a, b))


def ingamut(L, a, b):
    return all(-2e-4 <= c <= 1 + 2e-4 for c in lab2lin(L, a, b))


def lch(L, C, H):
    while True:
        a, b = C * math.cos(math.radians(H)), C * math.sin(math.radians(H))
        if ingamut(L, a, b) or C <= 0:
            return hexof(L, a, b)
        C -= 0.001


def lum(h):
    r, g, b = [s2l(int(h[i:i + 2], 16) / 255) for i in (0, 2, 4)]
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def con(x, y):
    a, b = lum(x), lum(y)
    return (max(a, b) + .05) / (min(a, b) + .05)


def lifted(h, by):
    L, a, b = rgb2lab(h)
    return hexof(min(1, max(0, L + by)), a, b)


def chroma(h):
    _, a, b = rgb2lab(h)
    return math.hypot(a, b)


def hue(h):
    _, a, b = rgb2lab(h)
    return math.degrees(math.atan2(b, a)) % 360


def tone(h, L, mc):
    l0, a, b = rgb2lab(h)
    c = math.hypot(a, b)
    want = min(c * L / l0, mc)
    k = want / c if c > 0 else 0
    return hexof(L, a * k, b * k)


def over(top, al, bot):
    return ''.join('%02X' % round(int(top[i:i + 2], 16) * al + int(bot[i:i + 2], 16) * (1 - al)) for i in (0, 2, 4))


def mix(x, y, t):
    return ''.join('%02X' % round(int(x[i:i + 2], 16) * (1 - t) + int(y[i:i + 2], 16) * t) for i in (0, 2, 4))


def readable(h, g, r=4.5):
    L, a, b = rgb2lab(h)
    c = h
    while con(c, g) < r and L < 1:
        L = min(1, L + 0.01)
        c = hexof(L, a, b)
    return c


def below(h, ceil=0.8):
    L, a, b = rgb2lab(h)
    return h if L <= ceil else hexof(ceil, a, b)


def chrom(h):
    return chroma(h) >= 0.07


STAGE_L, STAGE_C = float(sys.argv[1]), float(sys.argv[2])
SRC = sys.argv[3] if len(sys.argv) > 3 else 'themes2.json'
OV_L = float(sys.argv[4]) if len(sys.argv) > 4 else 0.19
OV_A = float(sys.argv[5]) if len(sys.argv) > 5 else 0.58
OUT = sys.argv[6] if len(sys.argv) > 6 else 'swatch2.png'


def roles(t, L):
    surf = lch(L, t['C'], t['H'])
    stage = tone(surf, STAGE_L, STAGE_C)
    rest = over(surf, 0.8, stage)
    raised = over(lifted(surf, 0.04), 0.8, stage)
    focus = over(lifted(surf, 0.105), 0.8, stage)
    t2 = lch(0.92, t.get('T2C', 0.035), t['H'])
    ink2 = below(t2)
    c1 = mix(ink2, rest, 0.30)
    c2 = mix('FFFFFF', stage, 0.40)
    ink3 = c1 if con(c1, rest) >= 4.5 else (c2 if con(c2, rest) >= 4.5 else readable(c2, rest))
    src = next(c for c in (t['accent'], t['primary'], t['secondary']) if chrom(c))
    acc = readable(src, focus)
    tagsrc = next((c for c in (t['secondary'], t2, t['primary'], t['accent']) if c != src and chrom(c)), None)
    tag = readable(tagsrc, focus) if tagsrc else acc
    ov = lch(t.get('OVL', OV_L), t['C'], t['H'])
    return dict(surf=surf, stage=stage, rest=rest, raised=raised, focus=focus, t2=t2, ink2=ink2, ink3=ink3,
                src=src, acc=acc, tagsrc=tagsrc, tag=tag, ov=ov)


T = json.load(open(SRC))


def col(v):
    return lch(*[float(x) for x in v.split(',')]) if ',' in v else v


for t in T:
    for k in ('accent', 'primary', 'secondary'):
        t[k] = col(t[k])
    t['lights'] = [col(c) for c in t['lights']]
try:
    F = ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf', 20)
    FB = ImageFont.truetype('C:/Windows/Fonts/segoeuib.ttf', 26)
    FS = ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf', 15)
except Exception:
    F = FB = FS = ImageFont.load_default()
W, H = 760, 300
img = Image.new('RGB', (W * 2, H * ((len(T) + 1) // 2)), 'black')
d = ImageDraw.Draw(img)
out = {}
for i, t in enumerate(T):
    L = t.get('L')
    if L is None:
        L = 0.40
        while L > 0.2:
            r = roles(t, L)
            if con(r['ink2'], r['focus']) >= 4.6 and con(r['ink3'], r['rest']) >= 4.5:
                break
            L -= 0.005
    r = roles(t, L)
    whitephoto = over(r['ov'], OV_A, 'FFFFFF')
    out[t['name']] = dict(L=round(L, 3), **r)
    print('%-14s L %.3f surf %s C %.3f H %3.0f stage %s C %.3f ov %s | ink/focus %.1f ink2/focus %.2f ink2/rest %.1f ink3/rest %.2f | acc %s->%s tag %s->%s | whitePhoto %.1f dL %.3f' % (
        t['name'], L, r['surf'], chroma(r['surf']), hue(r['surf']), r['stage'], chroma(r['stage']), r['ov'],
        con('FFFFFF', r['focus']), con(r['ink2'], r['focus']), con(r['ink2'], r['rest']), con(r['ink3'], r['rest']),
        r['src'], r['acc'], r['tagsrc'], r['tag'], con('FFFFFF', whitephoto),
        rgb2lab(r['rest'])[0] - rgb2lab(r['stage'])[0]))
    x0, y0 = (i % 2) * W, (i // 2) * H

    def photo(xx):
        g = int(40 + 170 * max(0, (xx - W * 0.35) / (W * 0.65)))
        return '%02X%02X%02X' % (g, g, g)

    for xx in range(W):
        col = over(r['ov'], OV_A, photo(xx))
        veil = 0.62 - 0.32 * min(1, xx / (W * 0.45)) if xx < W * 0.45 else 0.30 * max(0, 1 - (xx - W * 0.45) / (W * 0.55))
        col = over(r['stage'], veil, col)
        d.line([x0 + xx, y0, x0 + xx, y0 + H - 6], fill='#' + col)
    d.text((x0 + 16, y0 + 8), t['name'].replace('_', ' ').title(), fill='white', font=FB)
    px, py, pw, ph_ = x0 + 16, y0 + 48, W - 200, H - 70
    for xx in range(px, px + pw):
        under = over(r['ov'], OV_A, photo(xx - x0))
        d.line([xx, py, xx, py + ph_], fill='#' + over(r['stage'], 0.8, under))
    cards = [('rest', r['rest']), ('raised', r['raised']), ('focus', r['focus'])]
    for j, (nm, c) in enumerate(cards):
        cx = px + 12 + j * 178
        cy = py + 12
        d.rounded_rectangle([cx, cy, cx + 166, cy + 196], radius=8, fill='#' + c,
                            outline='#FFFFFF' if nm == 'focus' else '#' + over('FFFFFF', 0.22, c),
                            width=3 if nm == 'focus' else 1)
        d.text((cx + 10, cy + 8), 'Section', fill='#' + r['acc'], font=FS)
        d.text((cx + 10, cy + 30), 'Card title', fill='white', font=F)
        d.text((cx + 10, cy + 60), 'Secondary text', fill='#' + r['ink2'], font=FS)
        d.text((cx + 10, cy + 84), 'Tertiary text', fill='#' + r['ink3'], font=FS)
        d.text((cx + 10, cy + 112), 'Tag label', fill='#' + r['tag'], font=FS)
        d.rounded_rectangle([cx + 10, cy + 146, cx + 96, cy + 180], radius=6, fill='#' + r['acc'])
        d.text((cx + 22, cy + 151), 'Watch', fill='#000000' if lum(r['acc']) > 0.179 else '#FFFFFF', font=FS)
    for j, c in enumerate(t['lights']):
        d.ellipse([x0 + W - 170 + j * 40, y0 + 14, x0 + W - 170 + j * 40 + 26, y0 + 40], fill='#' + c)
    d.rectangle([x0 + W - 170, y0 + 60, x0 + W - 110, y0 + 100], fill='#' + t['primary'])
    d.rectangle([x0 + W - 105, y0 + 60, x0 + W - 45, y0 + 100], fill='#' + t['secondary'])
img.save(OUT)
json.dump(out, open('out2.json', 'w'), indent=1)
half = H * 4
img.crop((0, 0, W * 2, half)).save(OUT.replace('.png', 'a.png'))
img.crop((0, half, W * 2, img.size[1])).save(OUT.replace('.png', 'b.png'))

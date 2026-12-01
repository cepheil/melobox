"""
Builds the fictional demo library for store and website screenshots: the albums of
the UI prototype with tags, embedded covers and plausible lengths. No real music.

    python tools/demo-library/make_demo_library.py <out-dir>
    adb push <out-dir>/MeloboxDemo /sdcard/Music/

Needs ffmpeg and Pillow. The demo build (assemblePlayDemo) lists only Music/MeloboxDemo/.
"""
import math
import os
import random
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ALBUMS = [
    ("Белые ночи", "Северный ветер", 2019, "mp3", 222, ["Северный ветер", "Маяк", "Невесёлая песня", "Ладога", "Провода", "Утро", "Белая ночь", "Домой"]),
    ("Lumen Drift", "Low Tide Signals", 2021, "flac", 18, ["Low Tide", "Signal Fires", "Harbor Lights", "Undertow", "Glass Coast", "Morse", "Return"]),
    ("Квартал 9", "Ёлки во дворе", 2016, "opus", 160, ["Ёлки во дворе", "Девятый этаж", "Лифт", "Гаражи", "Снег идёт", "Фонари"]),
    ("Paper Moons", "Paper Moons", 2023, "flac", 280, ["Paper Moon", "Fold", "Origami Heart", "Crease", "Ink", "Night Print", "Tracing", "Last Page", "Recycled"]),
    ("Glass Harbor", "Night Ferry", 2018, "m4a", 200, ["Night Ferry", "Deck Lights", "Salt", "Crossing", "Foghorn"]),
    ("Сад камней", "Тишина", 2022, "flac", 32, ["Вступление", "Камень", "Вода", "Мох", "Ветер в соснах", "Тишина", "Шаги", "Песок", "Дождь", "Финал"]),
    ("Lumen Drift", "Afterglow EP", 2024, "mp3", 330, ["Afterglow", "Dusk Mode", "Ember"]),
    ("Белые ночи", "Город", 2015, "flac", 120, ["Город", "Метро", "Крыши", "Мосты", "Неон", "Последний трамвай"]),
]
GENRES = ["Indie", "Ambient", "Indie Pop", "Dream Pop", "Electronic", "Ambient", "Synthwave", "Indie"]
CODEC = {
    "mp3": ["-c:a", "libmp3lame", "-b:a", "192k", "-id3v2_version", "3"],
    "flac": ["-c:a", "flac", "-compression_level", "8"],
    "opus": ["-c:a", "libopus", "-b:a", "160k"],
    "m4a": ["-c:a", "aac", "-b:a", "192k"],
}
FONT = "C:/Windows/Fonts/bahnschrift.ttf"  # variable, has Cyrillic


def hsl(h, s, l):
    import colorsys
    r, g, b = colorsys.hls_to_rgb((h % 360) / 360, l, s)
    return int(r * 255), int(g * 255), int(b * 255)


def cover(path, artist, album, hue, style, seed):
    """1200x1200 artwork: a gradient field, one of four motifs, grain, and quiet type."""
    rnd = random.Random(seed)
    W = 1200
    base = Image.new("RGB", (W, W))
    px = base.load()
    c1, c2 = hsl(hue, .55, .55), hsl(hue + 40, .6, .18)
    for y in range(W):
        for x in range(0, W, 2):
            t = (x * .35 + y * .65) / W
            col = tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3))
            px[x, y] = col
            if x + 1 < W:
                px[x + 1, y] = col
    art = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(art)
    if style == 0:  # concentric rings, like a record
        for i in range(14):
            r = 80 + i * 34
            d.ellipse((W * .55 - r, W * .45 - r, W * .55 + r, W * .45 + r), outline=hsl(hue + i * 6, .7, .75) + (110,), width=6)
    elif style == 1:  # horizon and sun
        d.ellipse((380, 260, 820, 700), fill=hsl(hue + 25, .9, .7) + (235,))
        for i in range(9):
            y = 560 + i * 38
            d.rectangle((0, y, W, y + 14 + i * 2), fill=hsl(hue + 200, .45, .12) + (200,))
    elif style == 2:  # soft blobs
        for i in range(6):
            x, y, r = rnd.randint(100, 1100), rnd.randint(100, 1100), rnd.randint(160, 380)
            d.ellipse((x - r, y - r, x + r, y + r), fill=hsl(hue + rnd.randint(-40, 60), .75, rnd.uniform(.45, .75)) + (150,))
        art = art.filter(ImageFilter.GaussianBlur(70))
    else:  # grid of tiles
        for gx in range(6):
            for gy in range(6):
                if rnd.random() < .55:
                    s = 150
                    x0, y0 = 75 + gx * 175, 75 + gy * 175
                    d.rounded_rectangle((x0, y0, x0 + s, y0 + s), 28, fill=hsl(hue + gx * 8 + gy * 5, .6, rnd.uniform(.35, .8)) + (190,))
    img = Image.alpha_composite(base.convert("RGBA"), art)
    noise = Image.effect_noise((W, W), 40).convert("L")
    img = Image.composite(img, Image.new("RGBA", (W, W), (255, 255, 255, 255)), noise.point(lambda v: 255 if v > 18 else 230))
    d = ImageDraw.Draw(img)
    f1 = ImageFont.truetype(FONT, 64)
    f2 = ImageFont.truetype(FONT, 38)
    d.text((70, W - 170), album.upper(), font=f1, fill=(255, 255, 255, 240))
    d.text((72, W - 92), artist, font=f2, fill=(255, 255, 255, 200))
    img.convert("RGB").save(path, "JPEG", quality=88)


def loop_wav(path, hue, n, lossless):
    """An 8-second chord loop; tracks repeat it to their length. Lossless albums get a quiet
    noise floor, like a real recording: pure tones would compress to an implausible ~100 kbps FLAC."""
    base = 110 * 2 ** (((hue // 30) + n) % 12 / 12)
    chord = [base, base * 1.26, base * 1.5, base * 2]
    expr = "+".join(f"0.07*sin(2*PI*{f:.2f}*t)*(0.6+0.4*sin(2*PI*{0.25 + i * 0.1:.2f}*t))" for i, f in enumerate(chord))
    beat = "0.12*sin(2*PI*55*t)*exp(-12*mod(t,0.5))"
    if lossless:
        beat += "+0.03*(random(0)-0.5)"
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                    # Quoted: the commas inside mod() would otherwise split the filter graph.
                    f"aevalsrc=exprs='{expr}+{beat}|{expr}+{beat}':s=44100:d=8", path], check=True)


def main(out):
    root = os.path.join(out, "MeloboxDemo")
    tmp = os.path.join(out, "_tmp")
    os.makedirs(tmp, exist_ok=True)
    rnd = random.Random(7)
    for ai, (artist, album, year, fmt, hue, titles) in enumerate(ALBUMS):
        folder = os.path.join(root, artist, album)
        os.makedirs(folder, exist_ok=True)
        art = os.path.join(tmp, f"cover{ai}.jpg")
        cover(art, artist, album, hue, ai % 4, ai)
        discs = 2 if album == "Тишина" else 1
        per = math.ceil(len(titles) / discs)
        for i, title in enumerate(titles):
            wav = os.path.join(tmp, f"loop{ai}_{i}.wav")
            loop_wav(wav, hue, i, fmt == "flac")
            seconds = rnd.randint(150, 320)
            disc, num = (i // per + 1, i % per + 1) if discs > 1 else (1, i + 1)
            name = f"{num:02d} - {title}.{fmt}".replace("/", "_")
            dst = os.path.join(folder, name)
            tags = [("title", title), ("artist", artist), ("album_artist", artist), ("album", album), ("date", year),
                    ("track", f"{num}/{per}"), ("genre", GENRES[ai])]
            if discs > 1:
                tags.append(("disc", f"{disc}/{discs}"))
            if fmt != "m4a":
                # Like loud modern masters (-7…-11 dB to the -18 LUFS reference): the player then shows a
                # real attenuation ("Auto -3.4 dB") at the Normal level. MP4 has no standard atom for these.
                tags += [("REPLAYGAIN_TRACK_GAIN", f"{-rnd.uniform(7.0, 11.0):.2f} dB"), ("REPLAYGAIN_ALBUM_GAIN", f"{-(7.5 + ai * 0.35):.2f} dB"),
                         ("REPLAYGAIN_TRACK_PEAK", "0.988"), ("REPLAYGAIN_ALBUM_PEAK", "0.995")]
            meta = [x for k, v in tags for x in ("-metadata", f"{k}={v}")]
            cmd = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-stream_loop", "-1", "-i", wav]
            if fmt == "opus":
                # Ogg Opus carries the cover as METADATA_BLOCK_PICTURE; ffmpeg can't embed it, so a folder cover.jpg is used.
                cmd += ["-t", str(seconds), *meta, *CODEC[fmt], dst]
            else:
                cmd += ["-i", art, "-map", "0:a", "-map", "1:v", "-t", str(seconds), *meta, *CODEC[fmt],
                        "-c:v", "mjpeg" if fmt != "m4a" else "copy", "-disposition:v", "attached_pic", dst]
            subprocess.run(cmd, check=True)
        if fmt == "opus":
            Image.open(art).save(os.path.join(folder, "cover.jpg"), quality=88)
        print(f"{artist} — {album}: {len(titles)} tracks")
    print("done:", root)


if __name__ == "__main__":
    main(sys.argv[1])

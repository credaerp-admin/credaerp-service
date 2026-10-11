"""Build child-brand desktop icons from the approved CredaERP logo reference."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import argparse

PRODUCTS = {
    "credarx": ("CredaRx", (14, 165, 233), (37, 99, 235)),
    "credaretail": ("CredaRetail", (16, 185, 129), (5, 150, 105)),
}

def load_font(size):
    candidates = [
        "/System/Library/Fonts/SFNS.ttf",
        "/System/Library/Fonts/Helvetica.ttc",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    ]
    for candidate in candidates:
        try:
            return ImageFont.truetype(candidate, size)
        except OSError:
            continue
    return ImageFont.load_default()

def extract_mark(reference):
    # The supplied reference is a 1254px square logo lockup. Preserve only the
    # existing Creda C/data-mark and remove its white photography background.
    mark = reference.crop((45, 400, 330, 780)).convert("RGBA")
    pixels = mark.load()
    for y in range(mark.height):
        for x in range(mark.width):
            r, g, b, a = pixels[x, y]
            if r > 238 and g > 238 and b > 238:
                pixels[x, y] = (255, 255, 255, 0)
    return mark

def build_icon(mark, name, top, bottom):
    image = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((20, 20, 1004, 1004), radius=220, fill=(248, 250, 252, 255), outline=bottom + (255,), width=18)
    draw.rounded_rectangle((20, 20, 1004, 360), radius=220, fill=top + (255,))
    draw.rectangle((20, 180, 1004, 360), fill=top + (255,))

    fitted = mark.copy()
    fitted.thumbnail((520, 520), Image.Resampling.LANCZOS)
    image.alpha_composite(fitted, ((1024 - fitted.width) // 2, 245))

    font = load_font(92 if len(name) < 10 else 72)
    draw.text((512, 850), name, anchor="mm", font=font, fill=(7, 24, 43, 255))
    return image

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("reference", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    mark = extract_mark(Image.open(args.reference))
    for slug, (name, top, bottom) in PRODUCTS.items():
        icon = build_icon(mark, name, top, bottom)
        icon.save(args.output / f"{slug}_icon.png")
        icon.save(args.output / f"{slug}_icon.ico", sizes=[(256, 256), (128, 128), (64, 64), (32, 32), (16, 16)])

if __name__ == "__main__":
    main()

"""Create deterministic product-family icons from the shared Creda mark.

This is intentionally code-native artwork: each product keeps the shared C mark
but gets its own accent colour and short label. The generated PNG/ICO/ICNS
files are build inputs, not runtime configuration.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "assets"
ASSETS.mkdir(exist_ok=True)

PRODUCTS = {
    "credarx": ("Rx", (14, 165, 233), (37, 99, 235)),
    "credaretail": ("Rt", (16, 185, 129), (5, 150, 105)),
}

FONT = "/System/Library/Fonts/SFNS.ttf"
if not Path(FONT).exists():
    FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

def font(size):
    try:
        return ImageFont.truetype(FONT, size)
    except OSError:
        return ImageFont.load_default()

def make_icon(label, top, bottom):
    image = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((32, 32, 992, 992), radius=220, fill=bottom + (255,))
    draw.rounded_rectangle((72, 72, 952, 952), radius=190, fill=top + (255,))
    # Shared Creda C mark and product label.
    draw.arc((214, 205, 700, 700), start=42, end=318, fill="white", width=92)
    draw.polygon(((650, 265), (820, 360), (650, 455)), fill="white")
    draw.text((512, 760), label, anchor="mm", font=font(150), fill="white")
    return image

for slug, (label, top, bottom) in PRODUCTS.items():
    icon = make_icon(label, top, bottom)
    icon.save(ASSETS / f"{slug}_icon.png")
    icon.save(ASSETS / f"{slug}_icon.ico", sizes=[(256, 256), (128, 128), (64, 64), (32, 32), (16, 16)])

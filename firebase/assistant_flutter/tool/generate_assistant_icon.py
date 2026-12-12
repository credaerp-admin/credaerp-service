"""Generate the CredaERP Assistant launcher icon from the repository brand mark.

The desktop brand asset contains the full wordmark.  Mobile launchers need the
compact cloud/gear symbol, so this script extracts that symbol and adds a small
assistant badge while preserving the CredaERP palette.
"""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[3]
SOURCE = ROOT / "assets" / "credaerp_icon.png"
ANDROID = ROOT / "firebase" / "assistant_flutter" / "android" / "app" / "src" / "main" / "res"
IOS = ROOT / "firebase" / "assistant_flutter" / "ios" / "Runner" / "Assets.xcassets" / "AppIcon.appiconset"


def make_master() -> Image.Image:
    source = Image.open(SOURCE).convert("RGBA")

    # Coordinates cover the compact cloud/gear symbol in the existing 1024px
    # CredaERP icon while excluding the wordmark.
    # Include the open left cloud tail, then remove the final wordmark stroke
    # that sits immediately beside it in the source artwork.
    symbol = source.crop((768, 410, 945, 615))
    symbol.paste((255, 255, 255, 0), (0, 0, 14, symbol.height))
    symbol = symbol.resize((720, 720), Image.Resampling.LANCZOS)
    pixels = symbol.load()
    for y in range(symbol.height):
        for x in range(symbol.width):
            r, g, b, a = pixels[x, y]
            # The source has a white canvas; make it transparent so the symbol
            # sits cleanly on the Assistant tile background.
            if r > 242 and g > 242 and b > 242:
                pixels[x, y] = (255, 255, 255, 0)

    canvas = Image.new("RGBA", (1024, 1024), (247, 252, 253, 255))
    canvas.alpha_composite(symbol, (152, 118))

    # Small teal assistant badge: an outlined speech bubble with an A-shaped
    # mark, kept deliberately simple so it remains legible at launcher sizes.
    draw = ImageDraw.Draw(canvas)
    badge_box = (760, 760, 956, 956)
    draw.ellipse(badge_box, fill=(0, 177, 166, 255), outline=(255, 255, 255, 255), width=10)
    draw.rounded_rectangle((804, 813, 912, 888), radius=20, fill=(255, 255, 255, 255))
    draw.polygon([(825, 885), (842, 885), (825, 910)], fill=(255, 255, 255, 255))
    draw.line((833, 867, 858, 830, 883, 867), fill=(0, 125, 122, 255), width=9, joint="curve")
    draw.line((844, 853, 872, 853), fill=(0, 125, 122, 255), width=9)
    return canvas


def save(image: Image.Image, path: Path, size: int) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.resize((size, size), Image.Resampling.LANCZOS).save(path, format="PNG", optimize=True)


def main() -> None:
    master = make_master()

    android_sizes = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for density, size in android_sizes.items():
        save(master, ANDROID / density / "ic_launcher.png", size)

    ios_sizes = {
        "Icon-App-20x20@1x.png": 20,
        "Icon-App-20x20@2x.png": 40,
        "Icon-App-20x20@3x.png": 60,
        "Icon-App-29x29@1x.png": 29,
        "Icon-App-29x29@2x.png": 58,
        "Icon-App-29x29@3x.png": 87,
        "Icon-App-40x40@1x.png": 40,
        "Icon-App-40x40@2x.png": 80,
        "Icon-App-40x40@3x.png": 120,
        "Icon-App-60x60@2x.png": 120,
        "Icon-App-60x60@3x.png": 180,
        "Icon-App-76x76@1x.png": 76,
        "Icon-App-76x76@2x.png": 152,
        "Icon-App-83.5x83.5@2x.png": 167,
        "Icon-App-1024x1024@1x.png": 1024,
    }
    for filename, size in ios_sizes.items():
        save(master, IOS / filename, size)


if __name__ == "__main__":
    main()

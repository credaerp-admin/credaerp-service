"""Normalize product artwork for macOS Finder and Windows shell icons.

The approved product logos are square source images, but their artwork reaches
the canvas edges. Desktop shells compare the visible artwork bounds, so that
causes the CredaRx/CredaRetail icons to look larger than neighboring apps.
Keep the artwork unchanged and add a consistent transparent safe area around
each product icon before creating the platform containers.
"""

from pathlib import Path
import shutil
import subprocess
import tempfile

from PIL import Image, ImageChops, ImageDraw


ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "assets"
LOGOS = ROOT / "src" / "main" / "resources" / "images"
PRODUCTS = {
    "credaerp": "credaerp_logo.png",
    "credarx": "credarx_logo.png",
    "credaretail": "credaretail_logo.png",
}
CANVAS_SIZE = 1024
SAFE_SCALE = 0.80
CORNER_RADIUS_SCALE = 0.18


def normalize_logo(source: Path) -> Image.Image:
    original = Image.open(source).convert("RGBA")
    original.thumbnail(
        (round(CANVAS_SIZE * SAFE_SCALE), round(CANVAS_SIZE * SAFE_SCALE)),
        Image.Resampling.LANCZOS,
    )
    rounded_mask = Image.new("L", original.size, 0)
    ImageDraw.Draw(rounded_mask).rounded_rectangle(
        (0, 0, original.width - 1, original.height - 1),
        radius=round(original.width * CORNER_RADIUS_SCALE),
        fill=255,
    )
    original.putalpha(ImageChops.multiply(original.getchannel("A"), rounded_mask))
    canvas = Image.new("RGBA", (CANVAS_SIZE, CANVAS_SIZE), (0, 0, 0, 0))
    canvas.alpha_composite(
        original,
        ((CANVAS_SIZE - original.width) // 2, (CANVAS_SIZE - original.height) // 2),
    )
    return canvas


def build_child_icon(source: Path) -> Image.Image:
    """Render a child product on the same soft rounded tile as CredaERP."""
    artwork = Image.open(source).convert("RGBA")
    artwork.thumbnail(
        (round(CANVAS_SIZE * SAFE_SCALE), round(CANVAS_SIZE * SAFE_SCALE)),
        Image.Resampling.LANCZOS,
    )

    # Remove the source's flat white square so the shared beveled tile remains
    # visible behind the exact product wordmark and Creda mark.
    pixels = artwork.load()
    for y in range(artwork.height):
        for x in range(artwork.width):
            r, g, b, a = pixels[x, y]
            if r > 242 and g > 242 and b > 242:
                pixels[x, y] = (r, g, b, 0)
    artwork_mask = Image.new("L", artwork.size, 0)
    ImageDraw.Draw(artwork_mask).rounded_rectangle(
        (18, 18, artwork.width - 19, artwork.height - 19),
        radius=round(artwork.width * 0.18),
        fill=255,
    )
    artwork.putalpha(ImageChops.multiply(artwork.getchannel("A"), artwork_mask))

    canvas = Image.new("RGBA", (CANVAS_SIZE, CANVAS_SIZE), (0, 0, 0, 0))
    tile_box = (102, 102, 921, 921)
    tile_radius = 205

    shell = Image.new("RGBA", (CANVAS_SIZE, CANVAS_SIZE), (0, 0, 0, 0))
    shell_draw = ImageDraw.Draw(shell)
    shell_draw.rounded_rectangle(tile_box, radius=tile_radius, fill=(226, 232, 238, 255))
    shell_draw.rounded_rectangle(
        (tile_box[0] + 18, tile_box[1] + 18, tile_box[2] - 18, tile_box[3] - 18),
        radius=tile_radius - 18,
        fill=(248, 250, 252, 255),
    )
    canvas.alpha_composite(shell)
    canvas.alpha_composite(
        artwork,
        ((CANVAS_SIZE - artwork.width) // 2, (CANVAS_SIZE - artwork.height) // 2),
    )
    return canvas


def write_icns(image: Image.Image, destination: Path) -> None:
    with tempfile.TemporaryDirectory(prefix="creda-iconset-") as temp:
        iconset = Path(temp) / "product.iconset"
        iconset.mkdir()
        for size in (16, 32, 128, 256, 512, 1024):
            image.resize((size, size), Image.Resampling.LANCZOS).save(
                iconset / f"icon_{size}x{size}.png"
            )
            if size <= 512:
                image.resize((size * 2, size * 2), Image.Resampling.LANCZOS).save(
                    iconset / f"icon_{size}x{size}@2x.png"
                )
        subprocess.run(
            ["iconutil", "-c", "icns", "-o", str(destination), str(iconset)],
            check=True,
        )


def main() -> None:
    ASSETS.mkdir(exist_ok=True)
    for slug, logo_name in PRODUCTS.items():
        image = normalize_logo(LOGOS / logo_name) if slug == "credaerp" else build_child_icon(LOGOS / logo_name)
        image.save(ASSETS / f"{slug}_icon.png")
        image.save(
            ASSETS / f"{slug}_icon.ico",
            sizes=[(256, 256), (128, 128), (64, 64), (48, 48), (32, 32), (16, 16)],
        )
        write_icns(image, ASSETS / f"{slug}_icon.icns")
        print(f"generated {slug}_icon.png/.ico/.icns")


if __name__ == "__main__":
    main()

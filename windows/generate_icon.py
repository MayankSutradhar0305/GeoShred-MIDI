"""Generate crisp GeoShred MIDI Windows icon (.ico / .png) cleanly."""
import math
import os
from PIL import Image, ImageDraw


def ensure_icon(out_dir: str | None = None) -> str:
    if out_dir is None:
        out_dir = os.path.dirname(os.path.abspath(__file__))
    os.makedirs(out_dir, exist_ok=True)
    ico_path = os.path.join(out_dir, "geoshred.ico")
    png_path = os.path.join(out_dir, "geoshred.png")

    size = 256
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.rounded_rectangle([12, 12, size - 12, size - 12], radius=44, fill=(10, 15, 24, 255), outline=(57, 230, 28, 255), width=8)

    # Strings + MPE slide wave
    for y in (68, 108, 148, 188):
        draw.line([(36, y), (size - 36, y)], fill=(51, 65, 85, 255), width=3)
    pts = []
    for x in range(38, size - 37, 6):
        t = (x - 38) / (size - 76)
        y = 128 + math.sin(t * math.pi * 2.2) * 38
        pts.append((x, y))
    draw.line(pts, fill=(57, 230, 28, 255), width=10)
    draw.ellipse([78, 88, 114, 124], fill=(56, 189, 248, 255), outline=(255, 255, 255, 255), width=3)

    img.save(png_path, format="PNG")
    img.save(ico_path, format="ICO", sizes=[(256, 256), (128, 128), (64, 64), (48, 48), (32, 32), (16, 16)])
    return ico_path


if __name__ == "__main__":
    print(ensure_icon())

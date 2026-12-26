#!/usr/bin/env python3
"""Makes the home-screen icons in frontend/public from the logo's symbol. Needs Pillow. Run again only if the logo changes."""
from pathlib import Path
from PIL import Image

PUBLIC = Path(__file__).resolve().parent.parent / "frontend/public"
BACK = (0, 16, 42)
symbol = None
for part in ("road", "ring", "arc", "bolt", "car"):
    layer = Image.open(PUBLIC / f"logo/{part}.webp").convert("RGBA")
    symbol = layer if symbol is None else Image.alpha_composite(symbol, layer)
symbol = symbol.crop(symbol.getchannel("A").point(lambda a: 255 if a > 30 else 0).getbbox())


def icon(name, size, share):
    """share: how much of the width the symbol fills. Android may cut a maskable icon down to its middle 80%."""
    scale = size * share / max(symbol.size)
    small = symbol.resize((round(symbol.width * scale), round(symbol.height * scale)), Image.LANCZOS)
    out = Image.new("RGB", (size, size), BACK)
    out.paste(small, ((size - small.width) // 2, (size - small.height) // 2), small)
    out.save(PUBLIC / name, optimize=True)


print("Symbol:", symbol.size)
icon("icon-192.png", 192, 0.86)
icon("icon-512.png", 512, 0.86)
icon("icon-maskable-512.png", 512, 0.62)
icon("apple-touch-icon.png", 180, 0.80)

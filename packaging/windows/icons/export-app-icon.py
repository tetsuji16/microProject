"""Export microProject's application icon. Requires Inkscape 1.4 and Pillow 13.0.0."""
import argparse
from io import BytesIO
from pathlib import Path
import struct
import subprocess
from tempfile import TemporaryDirectory

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SIZES = (16, 20, 24, 32, 40, 48, 64, 128, 256)
UI = ROOT / "modules/microproject_ui/src/main/resources/com/microproject/ui/view/images"
STORE = HERE.parent / "store/assets"


def png(image):
    out = BytesIO()
    image.save(out, "PNG", compress_level=9)
    return out.getvalue()


def outputs():
    with TemporaryDirectory() as tmp:
        raster = Path(tmp) / "master.png"
        subprocess.run(
            ["inkscape", str(HERE / "microproject.svg"), "--export-width=1024",
             "--export-height=1024", f"--export-filename={raster}"], check=True)
        with Image.open(raster) as original:
            master = original.convert("RGBA")

    def icon(size):
        return master.resize((size, size), Image.Resampling.LANCZOS)

    entries = bytearray(struct.pack("<HHH", 0, 1, len(SIZES)))
    payload = bytearray()
    for size in SIZES:
        data = png(icon(size))
        offset = 6 + 16 * len(SIZES) + len(payload)
        entries.extend(struct.pack("<BBBBHHII", size % 256, size % 256, 0, 0, 1, 32,
                                   len(data), offset))
        payload.extend(data)

    yield HERE / "microproject.ico", bytes(entries + payload)
    for name, size in (("microproject-application-16.png", 16),
                       ("microproject-application.png", 128),
                       ("microproject-icon-master.png", 512)):
        yield UI / name, png(icon(size))
    for size in (44, 71, 150, 310):
        yield STORE / f"Square{size}x{size}Logo.png", png(icon(size))
    for size in (16, 24, 32, 48, 256):
        yield STORE / f"Square44x44Logo.targetsize-{size}.png", png(icon(size))
    yield STORE / "StoreLogo.png", png(icon(50))
    wide = Image.new("RGBA", (310, 150))
    wide.paste(icon(150), (80, 0))
    yield STORE / "Wide310x150Logo.png", png(wide)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify checked-in bytes without writing")
    args = parser.parse_args()
    mismatches = []
    for path, data in outputs():
        if args.check:
            if not path.is_file() or path.read_bytes() != data:
                mismatches.append(str(path.relative_to(ROOT)))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if mismatches:
        parser.exit(1, "Stale icon outputs:\n" + "\n".join(mismatches) + "\n")


if __name__ == "__main__":
    main()

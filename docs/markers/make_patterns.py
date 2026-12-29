"""Generate sheets of random shapes: texture for ARCore to follow on smooth ground such as asphalt.

Run:  python docs/markers/make_patterns.py

Writes patterns_A3.pdf and patterns_A4.pdf next to this script. The app doesn't recognise these
sheets, so print size doesn't matter and they need no scan. Print each page only once.
"""
import itertools

from PIL import Image, ImageChops, ImageDraw

from make_markers import DPI, FILES, OUT, PAGES, SIZE, font, marker, px, shapes

COUNT = 12
MARGIN_MM = 10  # most printers can't print to the edge


def sheet(im: Image.Image, number: int, page_mm: tuple[int, int]) -> Image.Image:
    w, h = px(page_mm[0]), px(page_mm[1])
    m = px(MARGIN_MM)
    pg = Image.new("1", (w, h), 255)
    pg.paste(im.resize((h, h), Image.NEAREST).crop((m, m, w - m, h - m)), (m, m))
    ImageDraw.Draw(pg).text((w / 2, h - m + px(1)), f"TrackSeed pattern {number} of {COUNT}",
                            font=font(px(3)), fill=0, anchor="mt")
    return pg


def main() -> None:
    images = [shapes(f"trackseed-pattern-{i + 1}") for i in range(COUNT)]
    known = [marker(letter, f"trackseed-{letter}") for letter in "".join(FILES.values())]
    for a, b in [*itertools.combinations(images, 2), *itertools.product(images, known)]:
        diff = ImageChops.logical_xor(a, b).histogram()[255] / (SIZE * SIZE)
        assert diff > 0.3, f"two sheets are too alike ({diff:.0%} of pixels differ)"
    for name, (page_mm, _) in PAGES.items():
        pages = [sheet(im, i + 1, page_mm) for i, im in enumerate(images)]
        pages[0].save(OUT / f"patterns_{name}.pdf", save_all=True, append_images=pages[1:], resolution=DPI)
        print(f"patterns_{name}.pdf: {len(pages)} pages")


if __name__ == "__main__":
    main()

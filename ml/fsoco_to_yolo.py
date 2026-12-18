"""
Converts the FSOCO bounding-box dataset (Supervisely format) to a YOLO dataset for the cone model.

    python fsoco_to_yolo.py <fsoco_bounding_boxes_train folder> <output folder> [--limit N]

- Removes the 140 px watermark border FSOCO adds to every image, and shifts the boxes with it.
- Shrinks images so the longer side is at most 1280 px (JPEG), so training reads them faster.
- Classes in the app's order: 0 blue, 1 yellow, 2 orange, 3 big_orange. unknown_cone boxes are dropped.
- Splits by source, never by image: frames of one video must not end up in both training and test. The source is
  the file-name prefix (the team whose car filmed it, e.g. amz_00805); the folder is only the team that labelled it.
- Skips the images FSOCO itself tagged with a labelling issue.
"""
import json
import random
import sys
from multiprocessing import Pool
from pathlib import Path

from PIL import Image

BORDER = 140
MAX_SIDE = 1280
CLASSES = {'blue_cone': 0, 'yellow_cone': 1, 'orange_cone': 2, 'large_orange_cone': 3}
NAMES = ['blue', 'yellow', 'orange', 'big_orange']
SHARE = {'test': 0.10, 'val': 0.10}  # of the images; the rest is train


def yolo_lines(ann: dict) -> list[str]:
    """The label lines of one image, in fractions of the image without its border."""
    w, h = ann['size']['width'] - 2 * BORDER, ann['size']['height'] - 2 * BORDER
    lines = []
    for o in ann['objects']:
        if o['classTitle'] not in CLASSES:
            continue
        (x1, y1), (x2, y2) = o['points']['exterior']
        x1, x2 = sorted((min(max(x1 - BORDER, 0), w), min(max(x2 - BORDER, 0), w)))
        y1, y2 = sorted((min(max(y1 - BORDER, 0), h), min(max(y2 - BORDER, 0), h)))
        if x2 - x1 < 1 or y2 - y1 < 1:
            continue  # the box lay in the border
        lines.append(f"{CLASSES[o['classTitle']]} {(x1 + x2) / 2 / w:.5f} {(y1 + y2) / 2 / h:.5f} {(x2 - x1) / w:.5f} {(y2 - y1) / h:.5f}")
    return lines


def source(ann_path: Path) -> str:
    return ann_path.name.split('_')[0].lower()


def split_sources(counts: dict[str, int]) -> dict[str, str]:
    """Whole sources to test and val until each holds about its share of the images; the rest to train."""
    sources = sorted(counts)
    random.Random(0).shuffle(sources)  # fixed seed: the same split on every run
    total, split, filled = sum(counts.values()), {}, {k: 0 for k in SHARE}
    for t in sources:
        # A source that would overshoot a share by half stays in train (amz alone is a third of FSOCO).
        part = next((k for k in SHARE if filled[k] < SHARE[k] * total and filled[k] + counts[t] <= 1.5 * SHARE[k] * total), 'train')
        split[t] = part
        if part != 'train':
            filled[part] += counts[t]
    return split


def convert(job):
    ann_path, out, part = job
    ann = json.loads(ann_path.read_text(encoding='utf-8'))
    if any(t['name'].startswith('issue') for t in ann['tags']):
        return 'skipped'
    name = Path(ann_path.stem).stem  # e.g. amz_00805: unique across FSOCO's folders
    im = Image.open(ann_path.parent.parent / 'img' / ann_path.stem).convert('RGB')
    im = im.crop((BORDER, BORDER, im.width - BORDER, im.height - BORDER))
    im.thumbnail((MAX_SIDE, MAX_SIDE))
    im.save(out / 'images' / part / f'{name}.jpg', quality=92)
    lines = yolo_lines(ann)
    (out / 'labels' / part / f'{name}.txt').write_text('\n'.join(lines) + ('\n' if lines else ''))
    return part


def self_check():
    # The worked example: ampera/amz_00805.png, 2872 x 920, a blue cone from (2377, 198) to (2398, 224).
    ann = {'size': {'width': 2872, 'height': 920}, 'objects': [
        {'classTitle': 'blue_cone', 'points': {'exterior': [[2377, 198], [2398, 224]]}},
        {'classTitle': 'unknown_cone', 'points': {'exterior': [[500, 300], [520, 330]]}},
        {'classTitle': 'yellow_cone', 'points': {'exterior': [[10, 10], [100, 100]]}},  # wholly in the border
    ]}
    assert yolo_lines(ann) == ['0 0.86709 0.11094 0.00810 0.04063'], yolo_lines(ann)
    split = split_sources({'big': 80, 'b': 10, 'c': 10})
    assert split['big'] == 'train' and sorted(split.values()) == ['test', 'train', 'val'], split
    assert source(Path('ampera/ann/amz_00805.png.json')) == 'amz'


if __name__ == '__main__':
    self_check()
    src, out = Path(sys.argv[1]), Path(sys.argv[2])
    limit = int(sys.argv[sys.argv.index('--limit') + 1]) if '--limit' in sys.argv else None
    anns = sorted(src.glob('*/ann/*.json'))
    counts = {}
    for a in anns:
        counts[source(a)] = counts.get(source(a), 0) + 1
    split = split_sources(counts)
    for part in ('train', 'val', 'test'):
        (out / 'images' / part).mkdir(parents=True, exist_ok=True)
        (out / 'labels' / part).mkdir(parents=True, exist_ok=True)
        n = sum(counts[t] for t in split if split[t] == part)
        print(f"{part:5}: {n:5} images ({n / len(anns):.0%}) from {', '.join(t for t in sorted(split) if split[t] == part)}")
    jobs = [(a, out, split[source(a)]) for a in anns]
    if limit:
        jobs = random.Random(1).sample(jobs, limit)
    results = {}
    with Pool() as pool:
        for i, r in enumerate(pool.imap_unordered(convert, jobs, chunksize=8), 1):
            results[r] = results.get(r, 0) + 1
            if i % 500 == 0:
                print(f'{i}/{len(jobs)}', flush=True)
    print('images:', results)
    (out / 'fsoco.yaml').write_text(
        f"path: {out.resolve().as_posix()}\ntrain: images/train\nval: images/val\ntest: images/test\nnames:\n"
        + ''.join(f'  {i}: {n}\n' for i, n in enumerate(NAMES)))
    print('written', out / 'fsoco.yaml')

# Alignment markers

Markers A and B align the track plan in the app. Marker A fixes the position, and the line from A to B sets the heading. Where both go is part of the track: drag them on the map in the dashboard (**Edit track**). By default A is at the origin and B at (3, 0). They need at least 2 m between them, and a long track needs more. Markers C to H are optional: they correct the drift that builds up while walking, and give ARCore something to follow on smooth ground such as asphalt. The app recognises them with [ARCore Augmented Images](https://developers.google.com/ar/develop/augmented-images).

| File | Use |
|------|-----|
| `markers_A3.pdf` | Print this one. Page 1 is A and page 2 is B, each 270 mm wide. |
| `markers_A4.pdf` | For printers without A3. Each marker is 180 mm wide. |
| `markers_extra_A3.pdf`, `markers_extra_A4.pdf` | Markers C to H, one per page. Print them at the same size as A and B: the app has one marker size. |
| `patterns_A3.pdf`, `patterns_A4.pdf` | 12 different sheets of random shapes, not markers. See [Pattern sheets](#pattern-sheets). |
| `marker_A.png` to `marker_H.png` | Reference images the app registers with ARCore. The app's copies are in `android/app/src/main/assets/markers`. |
| `make_markers.py` | Regenerates the markers (`python docs/markers/make_markers.py`). |
| `make_patterns.py` | Regenerates the pattern sheets (`python docs/markers/make_patterns.py`). |

Prefer A3: ARCore only detects a marker once it fills at least 25% of the camera view, so a bigger print means you can stand further away.

## Printing

1. Print at **100% / actual size**. Turn off "fit to page" in the print dialog.
2. Measure the black frame and the 100 mm bar. The frame must measure 270 mm on A3 or 180 mm on A4. If it doesn't, the printer scaled the page.
3. Mount each sheet flat on rigid board, and laminate it or put it in a sleeve. Wrinkled or curved sheets track badly.
4. Lay each marker flat at its surveyed point, with the marker's centre on the point. The dashboard and the app show how far B goes from A.

## Extra markers (C to H)

1. Lay them flat among the cones before you align, 2 to 4 m apart, where the camera passes. Their position doesn't have to be measured. Tape the corners down: a marker that moves would move the track.
2. Scan A and B as usual.
3. Right after that, look at each extra marker from about 1 m, until the app says it is saved. It can't be saved after 10 m of walking without seeing a marker, or after the phone lost its position. On a long track, save them one after the other.
4. From then on, any marker in the picture corrects the track by itself. The app shows which one was last, how far the track had shifted, and how far you have walked since.

If a marker seems to have moved more than 1 m, the app doesn't use it. If it was drift, press **Realign** and scan it.

An extra marker is only as accurate as the track was when it was saved, so it stops drift from building up but doesn't improve the alignment itself. The app forgets the extra markers when you leave the camera.

## Pattern sheets

These only give ARCore something to follow on smooth ground. The app doesn't recognise them, so they need no scan and any print size works, but they can't correct drift or show how far the track shifted. Use them to fill the gaps between markers.

- Tape them flat about 1 m apart before you align, and don't move them during the session.
- Print each page once. Two copies of the same page can confuse ARCore.
- Use matte paper and don't laminate it: reflections hide the shapes.

## Width to register in the app

The app must register each image with the width that was actually printed. A wrong width gives the wrong scale for the whole track.

| Print | `addImage(..., widthInMeters)` |
|-------|--------------------------------|
| A3 | `0.270f` |
| A4 | `0.180f` |

If you print at another size, use the measured width of the black frame.

## Image quality score

Google's `arcoreimg` tool scores how well ARCore can detect an image, from 0 to 100, and Google recommends at least 75. Markers A and B score **100**; C to H are made the same way but were not scored. A plain checkerboard, as a control, scores 0.

To score a new or regenerated marker, get `arcoreimg` from the [ARCore Android SDK](https://github.com/google-ar/arcore-android-sdk/tree/main/tools/arcoreimg) and run:

```bash
arcoreimg eval-img --input_image_path=docs/markers/marker_A.png
```

A high score only means ARCore can find the image. It says nothing about how precise the position is, which still has to be measured in the field.

Regenerating the markers can change the letter's font on another machine. If you regenerate them, reprint them too, so the printed markers still match the PNGs.

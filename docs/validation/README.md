# Field validation

How to measure the three targets of the paper. Nothing here has been measured yet.

| Target | Measured by |
|---|---|
| Position error: median ≤ 15 cm, every cone within the tolerance (25 cm) | Tape measure, against the plan |
| Setup time: at least 30% less than the tape method | Stopwatch or the session report |
| Delay from the placer's tap to the dashboard: median ≤ 1 s | Shown in the dashboard during the session |

The offset in the session report is **what the phone measured**. It includes none of the phone's own error (markers in the wrong place, drift), so it does not replace the tape.

## Before the day

1. Print `docs/markers/markers_A3.pdf` at 100% (branch `dev_andre2`). Measure the black frame: 27 cm (A4: 18 cm). Choose the same size in the app's Settings.
2. Use a small track first: acceleration, 10 to 20 cones. Upload it in the dashboard and download it on the phone.
3. Set the phone and the computer to automatic time: the delay compares their two clocks.

## Position error

1. In the dashboard, check where markers A and B go on the track. Mark both points and lay marker A on its point, flat, with its centre on it.
2. Lay marker B on its point (3 m from A by default). If it has to go elsewhere, move it in the dashboard before the session, or in the alignment screen for this phone only. The error grows with the distance from the markers: 2 cm of error in B moves a cone 75 m away by about 50 cm with B at 3 m, and by 15 cm with B at 10 m.
3. Place every cone with the app and finish the session.
4. With the tape, measure the distance from each cone's centre to its planned point, set out from A and B by tape. Whoever measures should not see the app's numbers.
5. In the dashboard open the session, press **CSV**, and fill in the `tapeErrorCm` column.
6. Report the median and the maximum, and how many cones are above 25 cm. Repeat at least three times: once says little.

The `source` column says who measured each cone: `model` is the camera with the cone model, `manual` the dot. Do one run with each (the app has a button to change) and compare them with the tape.

To see the effect of the ground and of the extra markers (C to H, see `docs/markers`), do the same track on smooth asphalt with and without them. Note the "corrected … cm" the app shows at each marker: that is the drift since the last one.

To see the effect of drift, repeat once without pressing **Realign** and once pressing it several times along the track. The app also corrects by itself when a marker is in the picture, so keep the markers out of view in the first run.

## Setup time

Same track, same person, both methods, three times each, alternating which goes first so practice does not favour one. The session starts when the placer presses **Start session**, so aligning counts; laying the two markers does not, so time that separately and add it. For the tape method count everything from the empty field to the last cone, times the number of people.

## Delay

Keep the track open in the dashboard while the cones are placed. The Progress card shows the median of all live confirmations. Cones confirmed without a connection arrive late by design: if the phone lost its connection, note it.

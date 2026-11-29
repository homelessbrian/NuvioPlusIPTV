# Commercial detection on public TV recordings

This pool contains 17 episodes in 15 recordings. It includes studio sponsor reads, conventional ad breaks, back-to-back shows on local TV, a science program with a public-service announcement, and a drama with no paid breaks observed. The two Cleveland recordings each contain an episode of *Wheel of Fortune* followed by an episode of *Jeopardy!* on one continuous clock.

[episodes.json](episodes.json) identifies the Internet Archive item, exact filename, SHA-256 and duration of each copy. `commercials` has one reviewed timestamp inside each labeled break. `program` has timestamps that should play, including a prize reveal and a sitcom postscript after an ad. Both lists use seconds from the beginning of the named file. The five earlier recordings are `robin`, `sweater`, `bridge`, `motorcycle` and `kleebob`. The other ten recordings extend that pool.

| Recordings | What they test |
| --- | --- |
| [Robin vs. Mark](https://archive.org/details/y-2mate.com-classic-concentration-robin-vs-mark-480p) and [Devon vs. Ann](https://archive.org/details/y-2mate.com-classic-concentration-devon-vs-ann-480p) | Different episodes of the same 1988 game show with multi-spot breaks |
| [A Sweater for Rick](https://archive.org/details/Sweater1960), [The Bridge Group](https://archive.org/details/OzzieBridge), [David’s Motorcycle](https://archive.org/details/MotorCycleDavidNelson), [The Manly Arts](https://archive.org/details/TheManlyArts) | Different sponsor films, cast pitches and transitions back to the sitcom |
| [Kleebob Card Game](https://archive.org/details/Kleebob), [Jack Gets Robbed](https://archive.org/details/jackbenny-jackgetsrobbed) | Comedy with sponsor messages delivered by the cast |
| [You Bet Your Life](https://archive.org/details/youBetYourLife1954-SecretWordHouse), [What’s My Line?](https://archive.org/details/whatsMyLine), [Concentration, September 13, 1963](https://archive.org/details/Concentration13September1963) | Dealer messages, in-studio demonstrations and a prize description during gameplay |
| [Cleveland station change, September 2012](https://archive.org/details/wheel-of-fortune-jeopardy-wews-woio-2012) | Two successive air dates, local and political ads, breaks between programs, and game-show credits |
| [The Story of Emily Cameron](https://archive.org/details/FourStarPlayhouseTheStoryOfEmilyCameron) | False skips anywhere in this drama print, including dark scenes. The closing credits are missing |
| [Formation of Rocks](https://archive.org/details/watch-mr.-wizard-formation-of-rocks-upgrade) | Science demonstrations that should play. The breakfast PSA is unscored |

## Score a run

```sh
python3 tests/comskip/score.py tests/comskip/baseline
python3 tests/comskip/score.py /path/to/candidate-edls --case wews --case woio
```

The input directory must contain a recording-relative `<id>.edl` for each selected case. An empty file means the scan finished with zero retained markers. A missing file makes the command fail. The command counts reviewed break points covered, protected program points skipped, and the total seconds skipped on the ad-free drama. It counts EDL actions 0 and 3 with an inclusive start and exclusive end. Coverage at a point gives no credit for boundary accuracy. An interval can hit an ad and also skip surrounding program footage. For boundary changes, review the candidate start, end and the return to the show. The labels sample observable footage and do not enumerate every short spot, promo or sponsor credit.

The checked-in run covered 11 of 53 ad timestamps and skipped one of 61 protected program timestamps. On the twelve added episodes alone it covered 7 of 41 and skipped one of 50. The false skip on *The Manly Arts* starts at 28:08, after the Kodak pitch, and includes the postscript about how the stunts were filmed. The detector skipped zero seconds of the commercial-free drama. Some EDLs cover part of a break while missing its reviewed timestamp, particularly on the first Cleveland tape.

## Reproduce a recording

Select the source URL and checksum from the manifest. For example, run these commands from the repository root with Python 3, FFmpeg, curl and a compatible DVR executable. Set `DVR` to the absolute path of the executable on the machine running the scan.

```sh
set -eu
case_id=devon
work=$(mktemp -d)
python3 - "$case_id" "$work" <<'PY'
import json
import sys
from pathlib import Path
from urllib.parse import quote

key, work = sys.argv[1], Path(sys.argv[2])
items = json.loads(Path("tests/comskip/episodes.json").read_text())
item = next(entry for entry in items if entry["id"] == key)
url = "https://archive.org/download/{}/{}".format(quote(item["archive_id"], safe=""), quote(item["file"], safe=""))
(work / "url").write_text(url)
(work / "checksums").write_text(item["sha256"] + "  source.mp4\n")
PY
cd "$work"
curl -fL --retry 3 "$(cat url)" -o source.mp4
sha256sum -c checksums
ffmpeg -nostdin -v error -i source.mp4 -map 0:v:0 -map 0:a:0 -c copy -f mpegts "$case_id.ts"
printf '%s\n' output_edl=1 edl_skip_field=0 edl_offset=0 output_default=1 verbose=0 > comskip.ini
status=0
"$DVR" --threads=2 --ini=comskip.ini --output=. "$PWD/$case_id.ts" || status=$?
case "$status" in 0|1) ;; *) exit "$status" ;; esac
head -n 1 "$case_id.txt"
```

Check the completion header in `<id>.txt`. Comskip can return 1 when it finds commercials. Use Nuvio’s `RecordingCommercialDetector.verifiedEdl` with that header, native EDL and recording duration before scoring playback markers. A scan that fails validation has no score. Use a separate directory for each run.

The checked-in baseline used TV `dev` at `26fa08959`, the [pinned Comskip wrapper](../../native/dvr/README.md) built for Linux, and the app’s Kotlin completion and marker checks on the JVM. New recordings used two decoder threads. The retained earlier runs used four for `bridge`, three for `motorcycle` and `kleebob`, and two for the rest. The baseline measures detector output on finished local recordings. Provider cues, external EDLs and Android device playback are separate from this test. Archive item pages credit their contributors. The repository stores recording identifiers, labels and results only.

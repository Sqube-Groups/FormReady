# Form Ready 1.0: test report

30 December 2026. Android 16 emulator, 1080 × 2340, 16 KB pages.

| What | Result | How |
|---|---|---|
| Limits, DPI, white paper, PDF writing, joining, My documents | PASS | 23 unit tests |
| Lint, signature, version, no permissions, bundle | PASS | `release.py` |
| Photo 200 × 230, 20 to 50 KB; photo 3.5 × 4.5 cm with name and date | PASS | files measured: 21.6 KB and 43.6 KB, right pixels and DPI, no place in them |
| Signature 140 × 60, 10 to 20 KB | PASS | found by itself, white paper, 10.2 KB |
| Three papers in a PDF under 300 KB | PASS | 246 KB |
| 22.3 MB PDF under 500 KB | PASS | 487 KB, readable |
| Joining PDFs | PASS | 15 files and a mix of 60 pages compared with the originals on a computer, picture and text; two files joined in the app, all text kept; under 300 KB: 184 KB |
| Locked, damaged and wrong files | PASS | refused with a message |
| HEIC, WEBP and PNG to JPG and PNG, PDF to JPG | PASS | files opened |
| My documents: add, several at once, labels, order, rename, delete | PASS | tapped through in the app |
| A website takes a document through the file picker | PASS | uploaded in Chrome; the website received exactly the same file |
| Lock: asks, cancel, right PIN, asks again after a minute | PASS | tapped through in the app |
| ZIP of everything, and back into an empty app | PASS | contents compared |
| Sharing, saving with the path, files from other apps | PASS | tapped through in the app |
| Stopping a job, turning the phone, back | PASS | tapped through in the app |
| All 11 languages, dark, 150% text | PASS | looked at; nothing cut off |

Not tested yet: a real phone, Android 8 to 15, converting to WEBP, sharing into WhatsApp (it is not on the emulator), saving the ZIP in Google Drive, TalkBack, and the translations by native speakers.

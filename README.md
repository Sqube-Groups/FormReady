# Form Ready

Gets photos, signatures and papers ready for online forms, on Android 8.0 and newer: the right pixels, the right KB, the right kind of file. No ads, no account, no tracking, and no internet access. It also keeps your documents in order, under your own labels.

<p>
<img src="play-store/assets/screenshots/1-photo.png" width="24%" alt="Cutting a photo to the size a form asks for">
<img src="play-store/assets/screenshots/2-signature.png" width="24%" alt="A signature on clean white paper, 140 by 60 pixels and 10.2 KB">
<img src="play-store/assets/screenshots/8-my-documents.png" width="24%" alt="My documents, with labels for ID cards, education and photos">
<img src="play-store/assets/screenshots/5-kannada.png" width="24%" alt="The app in Kannada">
</p>

## What it does

- **Photo:** type the width, height, KB and DPI from the form's notice, in px, cm, mm or inch. Cut and turn the photo. Name and date under it if the form wants them.
- **Signature:** photograph it on paper. The app finds it, takes away shadows and yellow light, and puts it on white in the size you need.
- **Photos to PDF:** marks cards and other papers in one file, on A4, with white paper and a limit in KB if you like.
- **Join PDFs:** several files in one, in the order you like. Pages are copied as they are, so text stays text. A limit in KB is possible.
- **Make a PDF smaller:** stays under the KB you type.
- **Convert files:** HEIC, PNG, WEBP and JPG photos to JPG, PNG, WEBP or PDF, and PDF pages to photos, many at once.
- **My documents:** keeps files inside the app, each with a name and a label you make yourself. Arrange, rename, share, save or get them ready for a form. They can be locked with the screen lock of the phone, and saved all together as a ZIP file.
- **Straight to a website:** My documents appear in Android's own file picker, with your labels as folders.
- Shows the size, pixels and kind of the finished file. Saves it in Downloads or a folder you choose, shows the path, and shares it with other apps.
- Works on files shared from other apps.
- 11 languages: English, Kannada, Hindi, Telugu, Tamil, Malayalam, Marathi, Gujarati, Bengali, Punjabi and Odia. Light and dark.

The translations have not been reviewed by native speakers. Corrections are welcome: the texts are in `res/values-*/texts.xml`.

## Install

Download the APK from [Sqube apps](https://github.com/Sqube-Groups/apps), open it on your phone, and allow installing from that source when asked.

## Good to know

- Check the limits in the notice of your form. The common sizes in the app are only a start.
- Some forms count 1 KB as 1000 bytes, some as 1024. Finished files keep both limits whenever that is possible.
- If a file would be smaller than the form allows, empty data is added to it. The picture stays the same.
- In a PDF made smaller, the pages become pictures: text can't be copied any more, and a digital signature is lost. Keep the first file.
- My documents are gone when you uninstall the app or lose the phone. Save the ZIP file in a safe place, and again after changes. The ZIP has no password.
- When PDFs are joined, a digital signature in them is lost. Files the app can't copy, and those over your limit, are joined as pictures. The app says so.
- Finished files don't carry the place or other details of the photo.

## Privacy

The app asks for no permissions and can't use the internet. It works on copies and never changes your own files. A file leaves the phone only when you share it, or pick it for a website in the file picker. My documents are kept in the app's own storage, which other apps can't open. The lock keeps others from looking at them in the app. It does not encrypt them.

## Build

You need JDK 17, Python 3 and Android SDK 36.

```sh
./gradlew assembleDebug
```

`python3 release.py` runs the tests and checks, then writes the signed bundle and APK to `play-store/artifacts`. It never uploads anything. The signing key stays outside the project, in `~/.android/formready-signing`.

## Code

| File | Purpose |
| --- | --- |
| `Fit.java` | The best quality within the limits of a form |
| `Jpeg.java` | DPI and the smallest size, inside a finished JPG |
| `Ink.java` | White paper, and where the signature is |
| `PdfOut.java`, `Pdfs.java` | Writing, reading and shrinking PDFs |
| `Merge.java` | Joining PDFs without changing the pages |
| `Box.java`, `Picker.java` | My documents, and showing them in the file picker |
| `Pictures.java` | Opening, cutting, drawing and packing pictures |
| `Save.java`, `Shared.java` | Downloads, other folders, and handing files to other apps |
| `MainActivity.java`, `Work.java` | Pages, and what the user is working on |
| `CropView.java`, `Parts.java`, `Sheet.java`, `Ui.java`, `Look.java` | Parts, colours and font |

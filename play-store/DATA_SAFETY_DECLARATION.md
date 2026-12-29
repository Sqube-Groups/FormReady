# Form Ready: Data safety answers

For **App content > Data safety**. Rules: [Data safety form](https://support.google.com/googleplay/android-developer/answer/10787469).

| Data | Sent to us or others by the app? | Evidence |
|---|---|---|
| Photos, signatures, PDFs and names the user works with | No | Worked on in the app's own temporary folder. There is no internet permission. |
| Finished files | Only when the user shares them, to the app the user picks | `MainActivity.java`, `Shared.java` |
| My documents | Only when the user shares one, picks one in Android's file picker, or saves the ZIP | `Box.java`, `Picker.java`. Only Android itself can ask the picker part, and only for reading. |

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | No |

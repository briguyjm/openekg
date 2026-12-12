# OpenEKG Privacy Policy

Dec 12, 2026 · @Brian

## Summary

OpenEKG does not collect, transmit or sell any personal data. The app has no accounts, no analytics, no advertising and no servers, and it does not request internet access. Everything you record or enter stays on your device unless you choose to export or share it.

This policy applies to the OpenEKG Android app (package `org.openekg`).

## Information the app handles

OpenEKG stores the following on your device only. None of it is sent to the developer or any third party.

| Data | What it contains | Why |
| --- | --- | --- |
| ECG recordings | Decoded ECG signal, heart rate, signal-quality timeline, and optionally the raw microphone audio of the recording | To display, analyze and export your ECGs |
| Health profile | Name, birth date, sex, medications, medication allergies | Shown on your PDF reports and saved with each recording for context |
| Health measurements | Height, weight, blood pressure, cholesterol, triglycerides, blood sugar | To track vitals alongside your ECGs |
| Annotations | Tags, notes and questionnaire ratings you add to recordings | To help you spot patterns in Insights |
| Settings | App preferences and reminder time | To remember how you set up the app |

All of these fields are optional except the ECG recording itself. The app does not collect device identifiers, location, contacts or usage statistics.

## Permissions

| Permission | Why OpenEKG needs it |
| --- | --- |
| Microphone (`RECORD_AUDIO`) | To receive the ultrasonic signal from a compatible single-lead ECG device. Audio is processed on the device. The raw audio is saved only if "Save audio" is enabled, and is never uploaded. |
| Notifications (`POST_NOTIFICATIONS`) | To show the optional daily reminder to take an ECG. |
| Run at startup (`RECEIVE_BOOT_COMPLETED`) | To restore your daily reminder after the phone restarts. |

The microphone is used only while the recording screen is active. You can revoke any permission in Android Settings at any time.

## Storage, sharing and export

Your data is kept in OpenEKG's private app storage on your phone. The app opts out of Android's automatic cloud backup, so your data is not copied to Google Drive.

Data leaves your device only when you take one of these actions:

- **Share** a recording or PDF report: Android's share sheet opens and you choose the destination app (for example email or messaging). That app's own privacy policy then applies.
- **Save / export** a recording, PDF report or bulk export: you choose where the file is saved using Android's file picker.
- **Back up**: you choose where a single zip file of all recordings, your health profile and settings is saved. **Restore** reads a backup file you select.

Exported files and backups are not encrypted by OpenEKG. Store them somewhere you trust, as they may contain health information.

## Retention and deletion

You control how long data is kept. Delete individual recordings or measurements in the app, or clear everything by uninstalling OpenEKG or using Android Settings → Apps → OpenEKG → Storage → Clear storage. Because the developer never receives your data, there is nothing held elsewhere to delete.

## Children

OpenEKG is not directed at children under 13 and does not knowingly collect information from them.

## Not a medical device

OpenEKG is for personal record-keeping only. It is not a medical device and does not diagnose, treat or prevent any condition. Consult a qualified clinician about your heart health.

## Changes to this policy

If this policy changes, the updated version will be posted at this address with a new effective date. Material changes will also be noted in the app's release notes.

## Contact

Questions about this policy: Brian Mays, \[contact email\].

- [ ] Replace \[contact email\] with the support address listed in Play Console before publishing

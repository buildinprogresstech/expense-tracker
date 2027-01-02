---
title: Privacy policy
permalink: /privacy
---

# Sumslip: privacy policy

Effective date: 2026-12-31

Sumslip ("the app") is an Android app that reads receipts and keeps track of expenses. It has no server and
no account with us. This page says what the app does with your data. The app is open source:
<https://github.com/buildinprogresstech/expense-tracker>.

## What stays on your phone

Your expenses, categories, budgets, your monthly income if you enter it, settings and the line items of your receipts are stored in a database on your
phone. We never receive them. Your Gemini API key is stored encrypted with an Android Keystore key, is never backed up,
and is only sent to Google (see below).

Receipt photos and PDFs you scan or share are saved in your phone's gallery (`Pictures/Expenses`, `Documents/Expenses`)
and deleted by the app after the number of days you choose in Settings, unless you keep them.

## What is sent to other services

The app contacts these services directly from your phone. We run none of them and see none of the data.

- **Google Gemini API**: to read a receipt, the app sends the receipt image or PDF, and the names (and optional hints)
  of your expense categories, with **your own** Gemini API key. Google handles it under its own terms and privacy policy
  for the Gemini API (<https://ai.google.dev/gemini-api/terms>). The cost and quota are those of your key.
- **Google Drive**: if you turn on backups and sign in, the app saves a daily backup file in your own Google Drive,
  using the `drive.file` permission (the app can only see files it created). The backup holds your expenses,
  categories, budgets and any lines you split them into, your monthly income if you entered it, and settings. It never holds receipt files or your Gemini key. You can delete the backups from
  your Drive at any time, and disconnect in Settings → Backups.
- **Backup files**: if you choose Save to a file in Settings → Backups, the app writes the same backup (no receipt files, no Gemini key) to the place you pick. The file isn't encrypted and isn't sent anywhere by the app; keep it private and delete it when you no longer need it.
- **frankfurter.dev**: for foreign-currency receipts the app asks for an exchange rate. The request contains only
  currency codes and a date.

## Google user data (Google Drive)

Backups are optional. Only if you choose "Connect Google Drive" in Settings → Backups, the app asks Google for the
`https://www.googleapis.com/auth/drive.file` permission.

- **What the app accesses:** only the backup files the app itself creates in your Drive. It cannot see, list or open
  any other file in your Drive. It does not read your name, email address, contacts or any other Google account data.
- **How it is used:** to write a daily backup file, keep the 7 newest, and read one back when you choose Restore. The
  data goes straight between your phone and your Google Drive. It is not sent to us or to anyone else, and it is not
  used for advertising, analytics or any purpose other than backing up and restoring your own expenses.
- **Storage and retention:** the backup files stay in your Drive until you delete them (the app itself removes older
  ones, keeping the 7 newest). The access token stays on your phone, managed by Google Play services, and is removed
  when you disconnect or revoke access.
- **Sharing:** we do not share, sell or transfer Google user data. No person at Build-in-progress can read it, because
  it never reaches us.
- **Disconnect and delete:** use Settings → Backups → Disconnect, delete the files in your Drive, and revoke the app at
  <https://myaccount.google.com/permissions>.

The app's use and transfer of information received from Google APIs to any other app will adhere to the
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the
Limited Use requirements.

## What we don't do

No analytics, no advertising, no tracking, no crash-reporting service, and no account with us. We do not sell or share
data, because we do not have it.

## Photos and files

The app asks for no photo, camera-roll or storage permission. It reads a photo or PDF only when you take it with the
camera, share it to the app from another app, or pick it yourself (the camera, Android's photo picker or the folder
picker). The camera permission is used only to scan receipts.

## Deleting your data

- Uninstall the app, or clear its data in Android's Settings → Apps → Sumslip → Storage (earlier versions show as "Sumbook" or
  "Expenses"), to remove the database and settings from your phone.
- Receipt photos and PDFs in `Pictures/Expenses` and `Documents/Expenses` are ordinary files: delete them in the app's
  Receipts screen or in your gallery.
- Delete backups in your Google Drive (files made by the app), and revoke the app's access at
  <https://myaccount.google.com/permissions>.
- Receipts sent to Gemini are handled by Google under its terms; manage them in your Google AI account.

## Children

The app is not directed at children.

## Changes and contact

If this policy changes, the new version is published here with a new effective date. Questions:
<support@buildinprogress.ca>.

If you send feedback from the app, your email contains the app version, Android version and phone model, which you
can edit before sending.

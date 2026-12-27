---
title: Privacy policy
permalink: /privacy
---

# Expense Tracker: privacy policy

Effective date: 2026-12-26

Expense Tracker ("the app") is an Android app that reads receipts and keeps track of expenses. It has no server and
no account with us. This page says what the app does with your data. The app is open source:
<https://github.com/buildinprogresstech/expense-tracker>.

## What stays on your phone

Your expenses, categories, budgets, settings and the line items of your receipts are stored in a database on your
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
  categories, budgets and settings. It never holds receipt files or your Gemini key. You can delete the backups from
  your Drive at any time, and disconnect in Settings → Backups.
- **frankfurter.dev**: for foreign-currency receipts the app asks for an exchange rate. The request contains only
  currency codes and a date.

## What we don't do

No analytics, no advertising, no tracking, no crash-reporting service, and no account with us. We do not sell or share
data, because we do not have it.

## Photos and files

The app asks for no photo, camera-roll or storage permission. It reads a photo or PDF only when you take it with the
camera, share it to the app from another app, or pick it yourself (the camera, Android's photo picker or the folder
picker). The camera permission is used only to scan receipts.

## Deleting your data

- Uninstall the app, or clear its data in Android's Settings → Apps → Expense Tracker → Storage, to remove the
  database and settings from your phone.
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

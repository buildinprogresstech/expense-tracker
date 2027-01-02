---
title: Testing Sumslip
permalink: /testers
---

# Testing Sumslip

Sumslip was called Sumbook before version 0.12. If you joined as a Sumbook tester, you don't need to do anything.

Thank you for helping test Sumslip. It is an Android app for receipts and expenses. You photograph or share a
receipt, it is read for you, and you see your spending by category and month.

- It needs Android 12 or later.
- There is no account with us. Your data stays on your phone.
- Older versions show the name "Expenses" on the home screen. It is the same app.

**Why your help matters.** Google Play wants a group of testers to stay in the test for 14 days in a row before
the app can go public. So please **stay in the test for at least 14 days and open the app now and then.** If you
leave the test, your count starts over.

## Join and install

**Use the Google account your phone's Play Store uses, for every step.** This is the most common mistake. To
check which one it is: open the Play Store and tap your profile picture.

1. Join the Google Group: <https://groups.google.com/g/sumslip-testers>
2. Open the testing page <https://play.google.com/apps/testing/io.github.buildinprogresstech.expenses> and tap
   **Become a tester**.
3. Install it from the link on that page. The Play listing may still say Sumbook for a few days.

**Searching the Play Store won't find Sumslip** while it is in testing, even after you join. Use the links in
steps 1 and 2. Once it is installed, you'll find it under **Manage apps & device** in the Play Store.

**Check you're in.** The testing page says you are a tester, and the Play listing shows "You're a beta tester"
and an Install button.

**Trouble?** If Play says "Not available" or "app not found":

- Wait an hour after joining the group, then try again.
- Check that you used the right Google account (see above).
- Check that your phone has Android 12 or later.

Still stuck? Email [support@buildinprogress.ca](mailto:support@buildinprogress.ca).

If you installed the APK from GitHub before, Play updates it in place. It is the same app, so there is no need
to uninstall.

## The minimum test

You don't need any key for this. It is enough on its own.

1. Open Sumslip. Skip the Gemini key (the app says "You can also add it later in Settings").
2. Pick your tax region, currency and categories.
3. Add an expense by hand.
4. Set your income and budgets on the **Planner** tab: tap the summary to add your income, and tap a category
   to set its budget, then Save. Each category shows last month's spending against its budget (the last 12
   months for a yearly budget). After three months, the Planner and the dashboard may suggest raising a
   budget that's always over; it offers to take the money from a category you under-spend. The Budget review
   card at the bottom of the Planner sets how far over counts, or turns it off. In a category's sheet, tap
   **Break down** to build its budget from items like Hydro, Water and Phone; change an item any time and
   the budget follows.
5. Try the dark theme in **Settings → Appearance**.

Then open the app a few times a week for the 14 days.

## Reading receipts (optional)

Reading receipts needs your own free Gemini key from Google. Without a key, receipts wait unread. Any receipt
photo you already have will work.

1. Go to [Google AI Studio → API keys](https://aistudio.google.com/apikey) and sign in.
2. Tap **Create API key**.
3. Copy the key and paste it in the app under **Settings → Gemini API key**.

The details (free tier, limits, what Google does with free-tier data) are in the
[Gemini API key section of the README](https://github.com/buildinprogresstech/expense-tracker#gemini-api-key).

Things that can go wrong:

- Work or school Google accounts may not be allowed to create keys. Use a personal account.
- The free tier is not available in every country.
- To stop using the key, delete it in AI Studio.

## What to try

If you have a key, or a bit more time, try some of these:

- [ ] A receipt by photo
- [ ] A receipt shared from another app
- [ ] A PDF receipt
- [ ] Splitting a receipt across categories
- [ ] A receipt in a foreign currency
- [ ] Backing up to Google Drive and restoring (optional)
- [ ] "Find older receipts" after a reinstall (optional)

## Tell us what you think

**The easiest way is email:** write to [support@buildinprogress.ca](mailto:support@buildinprogress.ca). Say what
happened, your app version and your phone model. Screenshots are welcome, and email keeps them private.

Have a GitHub account? You can also [open an issue](https://github.com/buildinprogresstech/expense-tracker/issues/new/choose).
Choose **Bug report** or **Idea or improvement**. Please search first, and add a 👍 to an existing issue if
it matches yours.

Coming in a later update: **Settings → About → Send feedback** will fill in your version and phone for you.

## ⚠ GitHub issues are public

Anyone can read them. So:

- Never post your Gemini key.
- Don't attach real receipts or screenshots that show names, card numbers or addresses. Crop or blur them, or
  email them instead.

We remove anything personal we spot.

## Finding your app version

- In the Play Store, open Sumslip and look under **About this app**.
- Or open Android **Settings → Apps → Sumslip** (or "Sumbook" or "Expenses" on older versions), then **App details**. The version is at the
  bottom.
- Once the update with **Settings → About** ships, the version will be there too.

## Updates, reinstalling and leaving

While you are in the test, updates come from Google Play automatically. To update now, open the Play Store, tap
your profile picture, then **Manage apps & device**. Under **Updates available**, tap **See details**, then
**Update** next to Sumslip (or **Update all**).

To reinstall Sumslip after uninstalling, or on a new phone, first check that phone's Play Store uses the same
Google account you joined with (see Join and install). Then open the [testing page](https://play.google.com/apps/testing/io.github.buildinprogresstech.expenses)
and install from there. You can also open the Play Store, tap your profile picture, then **Manage apps & device →
Manage**, tap **This device → Not installed**, and find Sumslip. If it isn't there, use the testing page.

To leave the test, open the [testing page](https://play.google.com/apps/testing/io.github.buildinprogresstech.expenses)
and choose **Leave the program**. Sumslip then stops getting updates. You won't find it under **Beta** in the
Play Store; that list is only for public betas. Your data stays on the phone unless you uninstall the app.

How your data is handled: [privacy policy](/expense-tracker/privacy).

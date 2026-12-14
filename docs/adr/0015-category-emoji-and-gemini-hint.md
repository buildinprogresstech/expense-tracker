# 0015. Category emoji and Gemini hint

- Status: Accepted
- Date: 2026-12-14

## Context
Every category showed a fixed emoji (🧾 for any the user added) and Gemini picked a category from its name alone, so a custom
category such as "Baby" was often missed.

## Decision
- Each category row (`categories` table, database version 5) has an `emoji` and a `hint`; empty means the default emoji (the built-in one for the nine default names, 🧾 otherwise) and no hint.
- The emoji is picked from a curated list (`CATEGORY_EMOJIS` in `core/CategoryStyles.kt`), never typed. The hint is one line, at most 120 characters (`MAX_CATEGORY_HINT_LENGTH`). `styleCategory` decides.
- Hints go only in the fields request's category description (`"<Name>: <hint>. "`, `categoryDescription`). `FIELDS_PROMPT` and the Ontario items prompt are unchanged (ADR 0002).
- Emojis and hints are backed up: backup format version 3 adds `categoryStyles`. Older backups restore with default emojis; an app that only knows version 2 refuses a version 3 file instead of dropping the hints. Restore never fails over a style: `restorableStyles` drops a style for an unlisted category and blanks an emoji or hint that no longer passes.
- Editing the category list keeps each kept category's emoji and hint; removing a category removes its style (as it does its budget, ADR 0012).
- Colours stay by name; line items are not classified one by one.

## Alternatives considered
- A free emoji keyboard: no exact check, grapheme edge cases, and some emojis don't render on older Android versions.
- A separate styles table: the category row already exists and carries its style away on removal.
- Putting hints in the prompt text: they stay with the category list in the schema instead.

## Consequences
- The curated list can change between versions; a stored emoji that leaves it is blanked on restore and shows the default.
- Receipts already read are not re-sorted when a hint changes.
- Text typed by the user reaches Gemini (single line, capped), and only affects that user's own reading.

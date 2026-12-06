# 0010. Category rules

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commit 63cd765)

## Context
Categories are a user setting (ADR 0007), but old expenses and split ids refer to them by name.

## Decision
`editCategories` in `core/Settings.kt`: removing a category only takes it off the list; stored expenses keep it.
New categories are added above "Other" (`FALLBACK_CATEGORY`), which can't be removed. At most 30 categories (`MAX_CATEGORIES`), at most 40
characters each (`MAX_CATEGORY_LENGTH`), and no `~` (ADR 0009).

## Alternatives considered
Not recorded.

## Consequences
- An expense can carry a category that is no longer on the list.
- Removing a category does delete its budget (ADR 0012).

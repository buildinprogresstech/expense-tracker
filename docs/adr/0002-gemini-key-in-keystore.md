# 0002. Receipts read with the user's own Gemini key, kept in the Android Keystore

- Status: Accepted
- Date: 2026-12-04 (recorded after the fact on 2026-12-05; decided in commits 5f7b3a8, 6ee7fc1)

## Context
Reading a receipt needs a model. With no server of ours, the phone has to call the model itself, so someone has to
own the API key.

## Decision
The user supplies their own Gemini API key. `ReceiptReader.kt` and `ReadWorker` (`Queue.kt`) call Gemini from the
phone: the fields when a receipt is scanned, the line items only on request. Requests and answer parsing are in
`:core` (`core/GeminiRequests.kt`, `core/GeminiItems.kt`). The key is encrypted with an Android Keystore key
(`KeystoreSecret` in `Gemini.kt`) and is never in a backup or the repo. Ontario's items prompt stays word for word
the n8n one (`core/src/test/resources/items-prompt-ontario.txt` pins it).

## Alternatives considered
Not recorded.

## Consequences
- A restore on a new phone needs the key typed again.
- Changing the Ontario prompt breaks its test on purpose; it needs a deliberate decision.

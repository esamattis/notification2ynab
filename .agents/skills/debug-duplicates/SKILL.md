---
name: debug-duplicates
description: Use when the user reports duplicate YNAB transactions created by notification2ynab, asks why a notification was imported twice or wrongly marked duplicate, or asks to change duplicate detection. Holds what is known about how source apps re-post notifications and how to debug it from YNAB and app backups.
---

# Debug Duplicate Transactions

What is known about how duplicate notifications reach the app, how the app suppresses them, and how to find out what happened in a given case.

**Keep this skill current.** Whenever an investigation turns up something new (a new source app behavior, a new kind of duplicate, a check that was added or changed, a debugging step that worked or misled), update this file in the same change. Correct or delete anything that turns out to be wrong, and add the date (YYYY-MM-DD) to new findings. Do this without being asked.

## How Duplicates Arrive

### Google Wallet re-posts old transactions (found 2026-12-20)

- Wallet posts each payment with notification id `1001` and a per-transaction **tag**, so its key looks like `0|com.google.android.apps.walletnfcrel|1001|<tag>|<uid>`. The tag stays the same for one transaction.
- Wallet re-posts **old** transactions from the same day, usually within seconds of a **new** card payment. Observed gaps from the previous post of the same key: 34 s to ~51 min.
- A re-post has a **new `postTime`**, the same text and amount, and sometimes a **renamed merchant in the title** (`HSL` became `Helsinki Regional Transport Authority`, `Titityy` became `Lankakauppa Titityy`). The `groupKey` can also change.
- The key is not active when the re-post arrives, because the Wallet rules use "dismiss after import" and the app has already removed the notification. It is not confirmed whether dismissing is what makes Wallet re-post. Disabling dismiss on one Wallet rule for a day would test it.
- Re-posts were not seen hours later: payments in the evening did not re-post the afternoon's transactions.
- Declined payments come as `DECLINED - €…` and may also be re-posted. No rule matches them, so they stay `UNMATCHED`.

### Nordea mobile bank (found 2026-12-20)

- Nordea posts each payment once, with no tag and an id that increases by one per notification (`0|fi.nordea.mobilebank|1016|null|…`, then `1017`, …), across days. No re-posts were seen.
- The id **cycles from 1001 to 1040** and then starts over (1040 on Dec 10, 1001 on Dec 11), so the same key comes back after 40 payments, roughly every week or two. That is why the same-key check is limited to 24 hours and also requires the same amount. It would only misfire if 40 Nordea payments happened within 24 hours.

### The same payment from two apps

- Wallet and Nordea both notify about one card payment, seconds apart. Rules for the two apps may point at different YNAB accounts on purpose. The user sends the Nordea rule's imports to a separate account on purpose, so matching copies in two different accounts are not a bug. The app's duplicate checks are per account or per key and do not merge these.

### Exact redeliveries

- Android or the source app can redeliver the very same notification (same key, same content, same `postTime`), for example when the listener reconnects. These are dropped silently.

## How the App Suppresses Duplicates

All in `NotificationProcessor.processIncomingNotification` and `evaluateAndUpdate` (`app/src/main/java/fi/esamatti/notification2ynab/domain/NotificationProcessor.kt`):

1. **Unchanged in-place update.** The key is still active and content is identical: dropped silently (`FilteredOut`), nothing recorded.
2. **Exact redelivery.** The key was removed, but the content and `postTime` are identical: dropped silently, and the notification is dismissed again if the earlier row was imported or duplicate under a dismissing rule.
3. **Same key repeat (added 2026-12-20).** The rule matched and an earlier non-test row has the same key and the same parsed amount, within `max(24 h, duplicate window)`, with status `IMPORTED`, `PENDING`, `RETRYING`, `DUPLICATE` or `DELETED`: recorded as `DUPLICATE`. Payee, text and `postTime` are ignored. If the earlier row is itself a duplicate, `duplicateOfId` follows it to the original import. A changed amount is imported normally. A re-post of a deleted import stays suppressed, with no link to the deleted transaction. Query: `RecordedNotificationDao.findRecentByNotificationKey`.
4. **Same account, amount and payee** (case-insensitive) imported or queued within the duplicate window: recorded as `DUPLICATE`. Query: `RecordedNotificationDao.findRecentDuplicate`. It only compares against `IMPORTED`, `PENDING` and `RETRYING`, so it does not chain through earlier duplicates.

Checks 3 and 4 run only when the duplicate window is not Off (`duplicateWindowSeconds > 0`), and never for test notifications or explicit re-runs from History. A suppressed duplicate dismisses its source notification when the rule has "dismiss after import" on, and posts "Duplicate ignored" feedback.

Settings pitfall: the default window became 300 s in 0.7.0, but a value the user has ever saved is kept. The user's saved value was still 120 s on 2026-12-20.

## Debugging a Report

1. **Find out which version was running.** Compare the duplicates' times with the release tags (`git log --tags --simplify-by-decoration --format='%h %ad %d' --date=iso`). Commit times are UTC and the user's phone is in Finnish time (UTC+2, UTC+3 in summer).
2. **Read YNAB.** The Personal Access Token is the emsecrets secret `ynab`. List the plans first and pick the one the user names. Never print the token.

   ```bash
   emsecrets env T=ynab -- sh -c 'curl -fsS -H "Authorization: Bearer $T" https://api.ynab.com/v1/plans' > plans.json
   emsecrets env T=ynab -- sh -c 'curl -fsS -H "Authorization: Bearer $T" "https://api.ynab.com/v1/plans/<plan-id>/transactions?since_date=YYYY-MM-DD"' > tx.json
   jq -r '.data.transactions[] | [.date,.account_name,.payee_name,.amount,.memo,.cleared,.flag_color]|@tsv' tx.json
   ```

   Write these files to the scratchpad, not the repo. Amounts are milliunits. The app's memo usually includes `[HH:MM]`, the notification's `postTime` in local time (the `{{time}}` template variable). Several imports of one payment show up as identical amount and payee with different memo times, while the bank's own cleared import appears once.
3. **Get a backup from the user.** Ask the user to export one in Settings. It contains every recorded notification with `notificationKey`, `postTime`, `receivedAt`, `status`, title, text and the raw `payloadJson` (channel, groupKey, notification id and tag). Matched rows also carry `parsedAmountMilliunits`, `parsedPayee`, `parsedMemo`, `ynabAccountId`, `ynabTransactionId` and `duplicateOfId`; fields that are null (for example on `UNMATCHED` rows) are left out. The History screen does not show the key, so the backup is the only way to see it.
4. **Print the timeline.** Keep the script outside the backup's folder and run it with `-I`:

   ```bash
   python3 -I .agents/skills/debug-duplicates/scripts/timeline.py BACKUP.json --from 2026-12-16 --to 2026-12-16
   python3 -I .agents/skills/debug-duplicates/scripts/timeline.py BACKUP.json --package walletnfcrel --repeats-only
   ```

   Each line shows the key's id and tag, the status, and for a repeated key which row it repeats, how long after, and which payload fields changed. Look for:
   - repeats of one key that were `IMPORTED` more than once: check 3 should have caught them, unless the amount differed or the window was Off.
   - the same payment under different keys from the same app: neither check 3 nor 4 catches this if the payee changed or the gap is longer than the window. This would be a new behavior, so record it here.
   - repeats arriving right after a new payment from the same app: the Wallet re-post pattern.
5. **Check the user's settings in the backup** (`.settings.duplicateWindowSeconds`) and the rules (`.parsingRules[]`: package, target account, `dismissAfterImport`).
6. **Write down what you learned** in this skill before finishing.

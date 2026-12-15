# Template: approvals, history and Meta figures APIs

**For:** the frontend developer. **Status:** live on dev. **Date:** 2026-12-15.

| # | API | Screen |
|---|---|---|
| 1 | `GET /api/v1/analytics/template-approvals` | Analytics → Template approvals |
| 2 | `GET /api/v1/templates/{templateId}/history` | Template → History |
| 3 | `GET /api/v1/templates/{templateId}/meta-analytics` | Template → Clicks and cost |

**Permission:** `project.templates.view` for all three.
**Base URL (dev):** gateway `http://146.88.24.123:8085`, or template directly `http://146.88.24.123:8020`.
**Headers:** `X-Org-Id` and `X-Project-Id`; through the gateway also `Authorization`.
**Answers:** everything below is inside `data` of `{ success, status, code, message, data, errors, meta }`.

> **This service leaves out empty fields** instead of sending `null`. Treat a missing field as "no data": `row.approved ?? null`, never `?? 0`.

## Period

| Param | Values |
|---|---|
| `period` (API 1 and 3) | `TODAY`, `7D`, `30D` (default), `90D` |
| `from`, `to` | `yyyy-MM-dd`, both included. Send both or neither. 92 days at most; API 3 only reaches 90 days back |
| `timezone` | The project's time zone, for example `Asia/Kolkata`. Default `UTC`, so **always send it** |

---

## 1. Template approvals

How many templates Meta approved or rejected. For sends and reads of templates, use messaging's `/api/v1/analytics/templates`.

```
GET /api/v1/analytics/template-approvals?period=7D&timezone=Asia/Kolkata
```

```json
{
  "period": "7D", "timezone": "Asia/Kolkata", "from": "2026-12-14", "to": "2026-12-20",
  "totals": { "submitted": 26, "approved": 24, "rejected": 2, "failed": 1, "paused": 0, "disabled": 0, "approvalRate": 92.3 },
  "comparison": { "previousFrom": "2026-12-07", "previousTo": "2026-12-13" },
  "series": [ { "date": "2026-12-14", "submitted": 16, "approved": 14, "rejected": 0, "failed": 0, "paused": 0, "disabled": 0, "approvalRate": 100.0 } ],
  "rejectionReasons": [ { "reason": "INVALID_FORMAT", "count": 2 } ],
  "qualityChanges": [],
  "categoryChanges": [ { "changedAt": "2026-12-14T11:00:00Z", "templateId": 3685, "templateName": "welcome", "language": "en",
                         "changeType": "CATEGORY", "valueBefore": "UTILITY", "valueAfter": "MARKETING" } ],
  "countingSince": "2026-12-13", "asOf": "2026-12-20T12:00:00Z"
}
```

| Show | Use |
|---|---|
| Cards | `totals`. `failed` = Meta refused the request itself, so it isn't a rejection |
| Change against the period before | `comparison`: also has `submitted`, `approved`, `rejected`, `approvalRate`, `approvalRateChangePts` when there is data |
| Chart per day | `series` |
| Why templates were rejected | `rejectionReasons` (10 at most) |
| Lists of changes | `qualityChanges`, `categoryChanges` (same fields) |

- **No data yet:** recording started on `countingSince`. Earlier days have only `date`, and `totals` is `{}` when the period starts before it. Show "No data", not 0.
- `approvalRate` is missing on days with no approval and no rejection.

---

## 2. History of one template

```
GET /api/v1/templates/3685/history?size=50
```

Optional: `field` (`STATUS`, `QUALITY` or `CATEGORY`), `from` + `to` + `timezone`, `size` (1–100, default 50), `cursor`.

```json
{
  "items": [
    { "id": 5012, "changedAt": "2026-12-15T10:00:00Z", "field": "STATUS", "valueBefore": "PENDING", "valueAfter": "REJECTED", "reason": "INVALID_FORMAT" },
    { "id": 5011, "changedAt": "2026-12-15T09:00:00Z", "field": "STATUS", "valueAfter": "DRAFT" }
  ],
  "pagination": { "size": 50, "hasNext": false }
}
```

- Newest first. `valueBefore` is missing on the first entry of a new template; `reason` is there only when Meta gave one.
- **Load more:** send the same params plus `cursor` = `pagination.nextCursor`. Stop when `hasNext` is `false`.
- Changes before 13 Dec 2026 weren't recorded, so an old template can have an empty list.

---

## 3. Meta's clicks and cost

```
GET /api/v1/templates/3685/meta-analytics?period=30D&timezone=Asia/Kolkata
```

**Check `availability` first:**

| `availability` | Show |
|---|---|
| `AVAILABLE` | The figures |
| `NOT_ENABLED` | "Meta insights are off", and a button to switch them on (waba guide 105, API 3, using `wabaAccountId`). It can't be undone, so ask the user first |
| `NOT_ON_META` | "No Meta figures for this template" (a draft, or never accepted by Meta) |

```json
{
  "availability": "AVAILABLE", "wabaAccountId": 174, "insightsEnabledAt": "2026-12-01T08:00:00Z",
  "period": "CUSTOM", "timezone": "Asia/Kolkata", "from": "2026-12-12", "to": "2026-12-14", "currency": "INR",
  "totals": { "sent": 12, "delivered": 10, "read": 4, "clicks": 6, "amountSpent": 1.50, "costPerDelivered": 0.15, "costPerUrlButtonClick": 0.30 },
  "buttons": [ { "text": "Shop", "type": "URL", "tracked": true, "clicks": 5, "dailyUniqueClicks": 4 },
               { "text": "Stop", "type": "QUICK_REPLY", "tracked": false, "clicks": 1 } ],
  "series": [ { "date": "2026-12-12" },
              { "date": "2026-12-13", "sent": 12, "delivered": 10, "read": 4, "clicks": 6, "amountSpent": 1.50 } ],
  "asOf": "2026-12-15T12:00:00Z"
}
```

- A missing number means Meta reported nothing. Show "–", not 0.
- No `amountSpent`: the account is billed through a partner. Hide the cost cards.
- Figures are kept for up to an hour, so show `asOf` as "Updated at".
- **On dev every template answers `NOT_ENABLED` or `NOT_ON_META` today.** Build the `AVAILABLE` screen from the example above. It hasn't been tested with real Meta figures yet.

---

## Errors

| Status | Meaning | Do |
|---|---|---|
| 400 | `X-Org-Id` or `X-Project-Id` missing | Fix the call |
| 403 | The user doesn't have the permission | Hide the screen |
| 404 | The template isn't in this project | "Not found" |
| 422 | Bad period, date, time zone, `field`, size or cursor | Show `message` |
| 502 `WABA_CREDENTIALS_UNAVAILABLE` (API 3) | The Meta connection expired | "Reconnect the account" |
| 502, 504 (API 3) | Meta didn't answer | "Try again" |

More detail: the three `98-…` guides in this folder.

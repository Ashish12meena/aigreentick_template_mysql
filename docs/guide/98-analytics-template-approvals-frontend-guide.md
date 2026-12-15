# Analytics: template approvals

**For:** the frontend developer (Analytics page, Templates section).
**Status:** built 2026-12-14; live once template and the API gateway are deployed. Swagger (template): *Analytics → Template approvals*.
**Date:** 2026-12-14.

**`GET /api/v1/analytics/template-approvals`** is new. It shows:

- how many templates were sent to Meta for review
- how many Meta approved, rejected, paused or disabled
- the approval rate and the most common rejection reasons
- quality and category changes, with each template's name

It uses the same period frame as every other `/api/v1/analytics/*` report.

**Don't confuse it with `/api/v1/analytics/templates`.** That one is messaging's report on template **sends** (delivery, reads). This one is about **approval by Meta**.

---

## 1. Request

```
GET /api/v1/analytics/template-approvals?period=30D&timezone=Asia/Kolkata
GET /api/v1/analytics/template-approvals?from=2026-12-01&to=2026-12-16&timezone=Asia/Kolkata
Headers: as on every template call (organization and project are required)
```

| Param | Notes |
|---|---|
| `period` | `TODAY`, `7D`, `30D` (default) or `90D` |
| `from`, `to` | `yyyy-MM-dd`, both inclusive, at most 92 days. They win over `period` |
| `timezone` | **Send the project's time zone**: the value messaging returns as `timezone`. It sets which day each event falls on. Defaults to `UTC` and is returned as `timezone` |

**Permission:** the gateway requires **`project.templates.view`**.

---

## 2. A missing field means "no data"

We started recording template history recently.

- This service leaves empty fields out instead of sending `null`. Days before `countingSince` have only `date`. Show them as "No data", not 0.
- `totals` is `{}`, and `comparison` has only its dates, when their stretch starts before `countingSince`.
- When `countingSince` itself is missing, nothing has been recorded yet.

---

## 3. Response

```json
{
  "period": "7D", "timezone": "Asia/Kolkata", "from": "2026-12-14", "to": "2026-12-20",
  "totals": { "date": null, "submitted": 3, "approved": 1, "rejected": 3, "failed": 1,
              "paused": 1, "disabled": 0, "approvalRate": 25.0 },
  "comparison": { "previousFrom": "2026-12-07", "previousTo": "2026-12-13",
                  "submitted": 1, "approved": 1, "rejected": 0, "approvalRate": 100.0,
                  "approvalRateChangePts": -75.0 },
  "series": [ { "date": "2026-12-15", "submitted": 1, "approved": 0, "rejected": 1, "failed": 0,
                "paused": 0, "disabled": 0, "approvalRate": 0.0 } ],
  "rejectionReasons": [ { "reason": "INVALID_FORMAT", "count": 2 }, { "reason": "No reason given", "count": 1 } ],
  "qualityChanges":  [ { "changedAt": "2026-12-19T10:00:00Z", "templateId": 11, "templateName": "welcome",
                         "language": "en", "changeType": "QUALITY", "valueBefore": "GREEN", "valueAfter": "YELLOW" } ],
  "categoryChanges": [ { "changedAt": "2026-12-19T11:00:00Z", "templateId": 11, "templateName": "welcome",
                         "language": "en", "changeType": "CATEGORY", "valueBefore": "UTILITY", "valueAfter": "MARKETING" } ],
  "countingSince": "2026-12-13",
  "asOf": "2026-12-20T12:00:00Z"
}
```

| Field | Meaning |
|---|---|
| `submitted` | Sent to Meta for review: new templates, plus edits of an approved, rejected or paused template |
| `approved`, `rejected` | Meta's review decisions |
| `failed` | Meta refused the request itself (bad request, limits), so it was never reviewed. Not part of `approvalRate` |
| `paused`, `disabled` | Meta paused (usually low quality) or disabled a template |
| `approvalRate` | `approved ÷ (approved + rejected) × 100`, one decimal. `null` when there was neither |
| `comparison` | The same number of days just before `from`. `approvalRateChangePts` is the difference in percentage points |
| `series` | The same counts per day. Each event counts on the day it happened |
| `rejectionReasons` | Meta's reasons for the period's rejections, most frequent first, at most 10. Map known codes (e.g. `INVALID_FORMAT`) to friendly text; show anything else as-is |
| `qualityChanges`, `categoryChanges` | Each change in the period, oldest first. `templateName` is `null` if the template was deleted since. Times are UTC; show them in the project zone |

Approved, submitted and rejected counts are events, not templates. A template submitted, rejected, edited and approved in the same period adds 2 to `submitted`, 1 to `rejected` and 1 to `approved`.

---

## 4. Errors

| Status | When |
|---|---|
| 422 `VALIDATION_FAILED` | Unknown `period`, only one of `from`/`to`, `to` before `from`, more than 92 days, or an invalid `timezone`. The message starts with the field name |
| 403 | No `project.templates.view` (from the gateway) |

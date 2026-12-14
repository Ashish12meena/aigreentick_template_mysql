# Template change history (list)

**For:** the frontend developer (template detail page, History tab).
**Status:** built 2026-12-14; live once template is deployed (the gateway's existing `templates` route already covers the path). Swagger (template): *Templates → A template's status, quality and category changes*.
**Date:** 2026-12-14.

**`GET /api/v1/templates/{templateId}/history`** is new. It lists every change to one template, newest first:

- **status** changes (DRAFT → SUBMITTED → APPROVED / REJECTED / PAUSED …), with Meta's reason when it gave one
- **quality** rating changes (GREEN / YELLOW / RED)
- **category** changes (for example Meta moving a template from UTILITY to MARKETING)

It is a cursor list, like every `/api/v1/reports/*` list: no page numbers, no total.

---

## 1. Request

```
GET /api/v1/templates/1024/history
GET /api/v1/templates/1024/history?field=STATUS&size=50
GET /api/v1/templates/1024/history?from=2026-12-01&to=2026-12-16&timezone=Asia/Kolkata
GET /api/v1/templates/1024/history?cursor=<nextCursor from the page before>
Headers: as on every template call (organization and project are required)
```

| Param | Notes |
|---|---|
| `templateId` | The same id as `GET /api/v1/templates/{templateId}` |
| `field` | `STATUS`, `QUALITY` or `CATEGORY`. Leave it out for all three |
| `from`, `to` | `yyyy-MM-dd`, both inclusive, at most 92 days. Send both or neither. Without them you get the whole history |
| `timezone` | **Send the project's time zone** (the same value messaging returns as `timezone`). It decides which hours belong to `from` and `to`. Defaults to `UTC` |
| `cursor` | `pagination.nextCursor` from the page before, exactly as returned. Leave it out for the first page. Keep the other params the same while paging |
| `size` | 1 to 100, default 50 |

**Permission:** the gateway requires **`project.templates.view`**.

History is recorded from **13 Dec 2026**. Changes before that aren't in the list, so an older template's list starts at its first change after that date. A template created after that starts with a row where `valueBefore` is absent.

---

## 2. Response

```json
{
  "items": [
    { "id": 5014, "changedAt": "2026-12-16T10:00:00.412000Z", "field": "STATUS",
      "valueBefore": "PENDING", "valueAfter": "APPROVED" },
    { "id": 5013, "changedAt": "2026-12-16T09:00:00.101000Z", "field": "STATUS",
      "valueBefore": "REJECTED", "valueAfter": "PENDING" },
    { "id": 5012, "changedAt": "2026-12-15T10:00:00.123456Z", "field": "STATUS",
      "valueBefore": "SUBMITTED", "valueAfter": "REJECTED", "reason": "INVALID_FORMAT" },
    { "id": 5011, "changedAt": "2026-12-15T08:00:00Z", "field": "QUALITY",
      "valueBefore": "GREEN", "valueAfter": "YELLOW" }
  ],
  "pagination": { "size": 50, "hasNext": true, "nextCursor": "MTc5NzMyODgwMDEyMzQ1Nnw1MDEy" }
}
```

| Field | Use it for |
|---|---|
| `changedAt` | When it was recorded, UTC. Show it in the project's zone |
| `field` | Which column of the timeline row: `STATUS`, `QUALITY` or `CATEGORY` |
| `valueBefore` → `valueAfter` | The change. `valueBefore` is absent on the template's first status |
| `reason` | Meta's reason, when it gave one: rejections, pauses, failed submissions. Absent otherwise |
| `pagination.nextCursor` | Send it as `cursor` for the next page. **Absent on the last page** (`hasNext: false`) |

Some patterns worth labelling on screen:

- `REJECTED` / `APPROVED` / `PAUSED` → `PENDING`: the template was edited and went back to Meta for review.
- `SUBMITTED` → `FAILED`: Meta refused the request itself (it never reached review). `reason` carries Meta's message.

Rows that arrive while the user pages never shift a page: "Load more" never shows a row twice or skips one. To show changes recorded since the first page, reload from the start (no `cursor`).

---

## 3. Errors

| Status | When |
|---|---|
| 404 `TEMPLATE_NOT_FOUND` | The template isn't in this project |
| 422 `VALIDATION_FAILED` | `field` not STATUS/QUALITY/CATEGORY, only one of `from`/`to`, `to` before `from`, more than 92 days, an invalid `timezone`, `size` outside 1–100, or a `cursor` that wasn't returned by this list. The message starts with the field name |
| 403 | No `project.templates.view` (from the gateway) |

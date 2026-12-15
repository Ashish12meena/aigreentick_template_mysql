# Meta's clicks and cost for a template

**For:** the frontend developer (template detail page).
**Status:** built 2026-12-15; live once waba and template are deployed. The gateway's existing `templates` route already covers it. Swagger (template): *Templates → Meta's clicks per button and cost for a template*.
**Date:** 2026-12-15.

**`GET /api/v1/templates/{templateId}/meta-analytics`** is new. It shows two things only Meta knows:

- **clicks on link buttons that go straight to the customer's own site** (our own reports only see quick replies and tracked links)
- **what the template cost**

## 1. Request

```
GET /api/v1/templates/1024/meta-analytics?period=30D&timezone=Asia/Kolkata
GET /api/v1/templates/1024/meta-analytics?from=2026-12-01&to=2026-12-15&timezone=Asia/Kolkata
Headers: as on every template call (organization and project are required)
```

| Param | Notes |
|---|---|
| `period` | `TODAY`, `7D`, `30D` (default) or `90D` |
| `from`, `to` | `yyyy-MM-dd`, both inclusive. Send both or neither; they win over `period`. **Only the last 90 days**, because Meta keeps no more |
| `timezone` | **Send the project's time zone.** It only decides which day is "today" |

**Permission:** the gateway requires **`project.templates.view`**.

## 2. Check `availability` first

| `availability` | Meaning | Show |
|---|---|---|
| `AVAILABLE` | The figures are below | The figures |
| `NOT_ENABLED` | Insights are not switched on for this WABA | A "Switch on Meta insights" button that calls `POST /api/v1/waba-accounts/{wabaAccountId}/template-insights`. **Ask the user first: it cannot be undone.** See `98-template-insights-opt-in-frontend-guide.md` in the waba repo |
| `NOT_ON_META` | A draft, or a template Meta never accepted | "No Meta figures for this template" |

For the last two there are no `totals`, and `buttons` and `series` are empty.

## 3. Response

```json
{
  "availability": "AVAILABLE",
  "wabaAccountId": 42,
  "insightsEnabledAt": "2026-12-01T08:00:00Z",
  "period": "CUSTOM", "timezone": "Asia/Kolkata", "from": "2026-12-12", "to": "2026-12-14",
  "currency": "INR",
  "totals": { "sent": 12, "delivered": 10, "read": 4, "clicks": 6,
              "amountSpent": 1.50, "costPerDelivered": 0.1500, "costPerUrlButtonClick": 0.3000 },
  "buttons": [
    { "text": "Shop", "type": "URL", "tracked": true, "clicks": 5, "dailyUniqueClicks": 4 },
    { "text": "Stop", "type": "QUICK_REPLY", "tracked": false, "clicks": 1 },
    { "text": "Our site", "type": "URL", "tracked": false }
  ],
  "series": [
    { "date": "2026-12-12" },
    { "date": "2026-12-13", "sent": 10, "delivered": 8, "read": 4, "clicks": 5,
      "amountSpent": 1.20, "costPerDelivered": 0.1500, "costPerUrlButtonClick": 0.3000 },
    { "date": "2026-12-14", "sent": 2, "delivered": 2, "clicks": 1,
      "amountSpent": 0.30, "costPerDelivered": 0.1500, "costPerUrlButtonClick": 0.3000 }
  ],
  "asOf": "2026-12-15T12:00:00Z"
}
```

| Field | Use it for |
|---|---|
| any missing number | **Meta reported nothing. Show "–", not 0** |
| `timezone` | The zone of the days. This is the WhatsApp account's own zone at Meta, so it can differ from the project's |
| `currency` | The currency of every amount. Can be missing; then show the amounts without a symbol |
| `totals.clicks` | URL and quick-reply taps together |
| `amountSpent` and the two costs | Missing for accounts billed through a partner's credit line (for example Pinnacle). Hide the cost cards then |
| `buttons[]` | URL and quick-reply buttons. Meta reports by label, so carousel buttons with the same label are one entry |
| `buttons[].tracked` | One of our tracked links is on this button, so our own click reports count it too |
| `buttons[].dailyUniqueClicks` | Different people per day, added up. Someone who tapped on two days counts twice. Label it "daily unique", not "unique" |
| `asOf` | When Meta was asked. Answers are kept for up to an hour, so show "updated at" |

## 4. Differences from our own reports

- Numbers will not match `/api/v1/analytics/templates` exactly: Meta counts in the WhatsApp account's zone and only from the day insights were switched on.
- **Meta only tracks reads and clicks for 7 days after a message is sent.** Its documentation says the counts go back to zero after that, so `read` and `clicks` can look low on older days. `sent`, `delivered` and cost are not described this way. Show a short note near the chart.
- Meta counts clicks only for `MARKETING` and `UTILITY` templates.

## 5. Errors

| Status | When |
|---|---|
| 422 `VALIDATION_FAILED` | Bad period, dates or timezone; `from` more than 90 days back; `to` after today. The message starts with the field name |
| 404 `TEMPLATE_NOT_FOUND` | Not a template of this project |
| 502 `DEPENDENCY_FAILURE` | Meta refused or failed. Let the user try again |
| 502 `WABA_CREDENTIALS_UNAVAILABLE` | The account's Meta connection has expired. Ask the user to reconnect |
| 504 `TIMEOUT` | Meta did not answer in time |

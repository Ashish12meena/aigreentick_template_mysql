# Template picker: show only templates that can be used

**For:** the frontend developer (Opt-in / Opt-out acknowledgement picker, welcome / off-hours picker, and the same on a number's own settings). **Status:** live on dev. **Date:** 2026-12-23.

The picker keeps using the template list, with two new filters. Each row also says whether the template needs anything filled in.

## Request

```
GET /api/v1/templates/my-templates?status=APPROVED&needsInput=false&size=100
```

**Base URL (dev):** gateway `http://146.88.24.123:8085`.
**Headers:** `Authorization`, `X-Org-Id`, `X-Project-Id`.
**Permission:** `project.templates.view`, as before.

| Param | Meaning |
|---|---|
| `needsInput` | `false`: only templates that can be sent as they are (no `{{n}}` variable, no image/video/document/location header, not a carousel). `true`: only those that need something filled in. Leave it out for all. |
| `wabaPhoneNumberId` | Only templates this business number can send. Use the number's `id` from the number settings. |

All the existing params (`status`, `category`, `search`, `page`, `size`, `sort`, `order`) work as before.

## What to call

| Screen | Call |
|---|---|
| Opt-in / Opt-out page | `status=APPROVED&needsInput=false` |
| A number's own acknowledgements | `status=APPROVED&needsInput=false&wabaPhoneNumberId=<number id>` |
| Live Chat page: welcome / off-hours | `status=APPROVED&needsInput=false` |
| A number's own Live Chat: welcome / off-hours | `status=APPROVED&needsInput=false&wabaPhoneNumberId=<number id>` |

Also hide templates with `category: "AUTHENTICATION"`: they always need a code.

## Each row

```json
{
  "id": 3715,
  "name": "standard_text",
  "status": "APPROVED",
  "category": "MARKETING",
  "language": "en",
  "hasVariables": false,
  "needsInput": false
}
```

| Field | Meaning |
|---|---|
| `hasVariables` | The template has at least one `{{n}}` variable. |
| `needsInput` | Something must be filled in when sending. `false` = it can be used as an acknowledgement. |

## Errors

| Status, `code` | When | Show |
|---|---|---|
| `404 PHONE_NUMBER_NOT_IN_PROJECT` | `wabaPhoneNumberId` is not a number of this project. | Reload the number list. |
| `502 DEPENDENCY_FAILURE` | The number could not be checked right now. | "Could not load templates. Try again." |

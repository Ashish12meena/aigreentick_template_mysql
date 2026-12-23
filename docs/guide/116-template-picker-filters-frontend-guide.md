# Template picker: only templates that can be used

**For:** the frontend developer (Opt-in / Opt-out acknowledgement picker, a number's own acknowledgement settings). **Status:** built, not yet on dev. **Date:** 2026-12-23.

The picker keeps using the template list. Two new filters and two new row fields let it show only templates that can actually be saved.

```
GET /api/v1/templates/my-templates?status=APPROVED&needsInput=false&size=100
```

**Base URL (dev):** gateway `http://146.88.24.123:8085`, or template directly `http://146.88.24.123:8020`.
**Headers:** `X-Org-Id` and `X-Project-Id`; through the gateway also `Authorization`.

## New filters (both optional)

| Param | Meaning |
|---|---|
| `needsInput` | `false`: only templates that can be sent as they are: no `{{n}}` variable, no image/video/document/location header, not a carousel. `true`: only those that need something filled in. Leave it out for all. |
| `wabaPhoneNumberId` | Only templates this business number can send, i.e. those of its WhatsApp Business Account. Platform number id, the same one the number settings use. |

## New fields on every row

| Field | Meaning |
|---|---|
| `hasVariables` | The template has at least one `{{n}}` variable. |
| `needsInput` | A send must fill something in (variable, header file or location, carousel). `false` = it can be an acknowledgement. |

## What to call

| Screen | Call |
|---|---|
| Opt-in / Opt-out page (project) | `status=APPROVED&needsInput=false` |
| A number's own acknowledgements | `status=APPROVED&needsInput=false&wabaPhoneNumberId=<number id>` |

Still leave out `category=AUTHENTICATION` templates.

## Errors

| Status, `code` | When | Show |
|---|---|---|
| `404 PHONE_NUMBER_NOT_IN_PROJECT` | `wabaPhoneNumberId` is not a number of this project. | Reload the number list. |
| `502 DEPENDENCY_FAILURE` | The WhatsApp account service did not answer while checking the number. | "Could not load templates. Try again." |

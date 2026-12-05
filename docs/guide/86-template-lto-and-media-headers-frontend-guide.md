# Templates: limited-time offers and media headers

For frontend developers working on the template builder.

Two kinds of template were failing at Meta even though our API answered `201`:

| Template | Meta's error | Cause |
|---|---|---|
| Limited-time offer | `component of type LIMITED_TIME_OFFER is missing expected field(s) (limited_time_offer)` | The backend dropped `limitedTimeOffer`. **Fixed in the backend.** No frontend change is needed. |
| Image, video or document header, including carousel cards | `This carousel template contains a card (index=0) with an invalid media sample.` | The builder sends a media-server URL as `headerHandle`. **The frontend must change.** See §2. |

---

## 1. Limited-time offer (no change needed)

Keep sending the component as you do now:

```json
{
  "type": "LIMITED_TIME_OFFER",
  "limitedTimeOffer": {
    "text": "Expiring offer!",
    "hasExpiration": true
  }
}
```

| Field | Rule |
|---|---|
| `limitedTimeOffer` | Required on a `LIMITED_TIME_OFFER` component. |
| `limitedTimeOffer.text` | Required, at most 16 characters. |
| `limitedTimeOffer.hasExpiration` | `true` shows the offer's expiry in the message. It needs a `COPY_CODE` button in the template's `BUTTONS`. Put that button first. |

The `text` on the component itself is ignored. You can drop it, or keep sending it.

The API now returns `422` (see §3) instead of sending a broken template to Meta:

| `code` | When |
|---|---|
| `META_LTO_REQUIRED` | The component has no `limitedTimeOffer`. |
| `META_LTO_EXPIRATION_NEEDS_COPY_CODE` | `hasExpiration` is `true` but there is no `COPY_CODE` button. |
| `META_LTO_MARKETING_ONLY` | The template's category is not `MARKETING`. |

In `GET /api/v1/templates/{id}`, a limited-time offer component returns the offer text in
`text` and a new field, `hasExpiration`. To edit the template, send them back as
`limitedTimeOffer: { text, hasExpiration }`.

---

## 2. Media headers: send Meta's upload handle, not a URL

This applies to every `HEADER` with `format` `IMAGE`, `VIDEO` or `DOCUMENT`, both the
template's own header and the header of each carousel card.

Meta cannot read a sample image from a URL. `example.headerHandle` must hold the handle
Meta returns when the file is uploaded to it. A handle looks like `4:YmFubmVyLmpwZw==:aW1hZ2UvanBlZw==:ARb1...`: it starts with `4:`. Check only that it is
not a URL; do not check its exact format.

**Wrong** (what the builder sends today):

```json
"example": { "headerHandle": ["http://146.88.24.123:8030/api/v1/media/serve/org-5/proj-798/image/8075….jpg"] }
```

**Right:**

```json
"example": { "headerHandle": ["4:YmFubmVyLmpwZw==:aW1hZ2UvanBlZw==:ARb1..."] }
```

### Step 1: upload each file to Meta

Do this once for each header file: one call for the template header, one for each carousel card.

```
POST /api/v1/templates/media
Content-Type: multipart/form-data
X-Org-Id: <org id>
X-Project-Id: <project id>
X-Waba-Id: <WABA id the template is created on>
X-App-Id: <Meta app id of that WABA>

file=<the image, video or PDF>
```

The largest file accepted is 16 MB.

Response:

```json
{
  "success": true,
  "status": 200,
  "code": "SUCCESS",
  "message": "Media uploaded successfully",
  "data": {
    "fileName": "banner.jpg",
    "fileSize": 48213,
    "mimeType": "image/jpeg",
    "mediaUrl": "4:YmFubmVyLmpwZw==:aW1hZ2UvanBlZw==:ARb1...",
    "sessionId": "upload:MTphdHRh..."
  }
}
```

> **`data.mediaUrl` is the handle, not a URL.** The name is misleading. Do not try to
> display it as an image.

### Step 2: put the handle in the template

```json
{
  "type": "HEADER",
  "format": "IMAGE",
  "example": { "headerHandle": ["<data.mediaUrl from step 1>"] }
}
```

For a carousel, every card needs its own upload and its own handle.

### Previews in the builder

Keep using the media-server URL (`/api/v1/media/serve/...`) to show the image in the
builder. Just do not send it as `headerHandle`.

### Drafts

A draft is sent to Meta exactly as it was saved. Put handles in `headerHandle` before
saving a draft too, or submitting it will fail with the error below.

---

## 3. The error you now get

If any `headerHandle` is a URL, create, edit and draft submit all return `422`. Nothing is
saved and nothing is sent to Meta. There is one entry in `errors[]` for each bad handle, and
`field` points to it:

```json
{
  "success": false,
  "status": 422,
  "code": "VALIDATION_FAILED",
  "message": "Template violates 2 WhatsApp business rule(s)",
  "errors": [
    {
      "field": "template.components[1].cards[0].components[0].example.headerHandle[0]",
      "code": "META_MEDIA_HANDLE_NOT_UPLOADED",
      "message": "headerHandle must be the Meta upload handle, not a file URL. Upload the file with POST /api/v1/templates/media and send the data.mediaUrl it returns (it starts with 4:). Got: http://146.88.24.123:8030/..."
    },
    {
      "field": "template.components[1].cards[1].components[0].example.headerHandle[0]",
      "code": "META_MEDIA_HANDLE_NOT_UPLOADED",
      "message": "..."
    }
  ]
}
```

Use `code` to decide what to do and `field` to highlight the card. Do not parse `message`.

---

## 4. Checklist

- [ ] Each `IMAGE`, `VIDEO` and `DOCUMENT` header, including every carousel card, is uploaded with `POST /api/v1/templates/media`.
- [ ] `example.headerHandle` holds `data.mediaUrl` from that upload, never a `/media/serve/...` URL.
- [ ] Previews still use the media-server URL.
- [ ] A `422` with `META_MEDIA_HANDLE_NOT_UPLOADED` or `META_LTO_*` is shown on the field it names.
- [ ] Templates that already failed this way (for example ids 3671 and 3672) are created again. They cannot be resubmitted.

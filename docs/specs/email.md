# Spec — Email

| | |
| --- | --- |
| **Prefix** | `EML` |
| **Status** | Active |
| **Contract** | None: emails are not part of the HTTP API |
| **Related ADRs** | ADR-0002 (`docs/architecture/adr/0002-recover-passwords-with-single-use-hashed-tokens-emailed-after-commit.md`), ADR-0010 (`docs/architecture/adr/0010-render-emails-as-multipart-text-and-html-from-a-shared-thymeleaf-layout.md`) |
| **Last reviewed against code** | #672 |

## Purpose

How the transactional emails Conluz sends are built: their MIME structure, the shared layout of their HTML body,
how values are inserted into it, what it may load, and the `Reply-To` header. When an email is sent, to whom, and
what it says belong to the spec of the capability that sends it (for example `one-time-tokens.md`,
`memberships.md`). How emails are handed over after commit and what is logged is ADR-0002.

## Glossary

| Term | Meaning |
| --- | --- |
| Shared layout | The HTML template every email's HTML body is rendered from (`src/main/resources/email/layout.html`), with its plain-text counterpart (`layout.txt`). |
| CTA | Call to action: the link of an email that has one, shown as a button in the HTML body. |
| Value not written by the developers | Any text inserted into an email that does not come from the message bundles or the templates: names of people and communities, links, dates. |
| Public URL | `conluz.web.public-url` (`CONLUZ_PUBLIC_WEB_URL`), when it is an absolute `http` or `https` URL with a host and no query or fragment. |

## Rules

### EML-001 — Every email is multipart text and HTML

- **Status:** Active
- **Rule:** Every email MUST be sent as `multipart/alternative` with a plain-text part and an HTML part, in that
  order, both UTF-8, carrying the same information and the same link.
- **Rationale:** The HTML part makes the email recognisable. The plain-text part serves text-only clients and
  screen readers set to plain text, and spam filters penalise HTML-only mail.
- **Source:** #672, ADR-0010 §1

### EML-002 — Every HTML email uses the shared layout

- **Status:** Active
- **Rule:** Every HTML email MUST use the shared layout. A link MUST appear both as a CTA button and as visible
  text. The header MUST read "Conluz" without relying on images. The logo is loaded from
  `{public-url}/email/logo.png` with `alt="Conluz"`, and is omitted when the public URL is not configured.
- **Rationale:** A consistent identity makes the email recognisable. The link must still work when images are
  blocked or the button does not render.
- **Source:** #672, ADR-0010 §3 and §4

### EML-003 — Values are escaped in HTML and verbatim in text

- **Status:** Active
- **Rule:** Any value not written by the developers MUST be HTML-escaped in the HTML part and inserted verbatim
  in the plain-text part.
- **Rationale:** Names are entered by admins and members, so escaping prevents HTML injection in mail clients. The
  plain-text part is never interpreted, so escaping it would only garble names.
- **Source:** #672, ADR-0010 §2

### EML-004 — No remote resource but the logo, no script or tracking

- **Status:** Active
- **Rule:** HTML emails MUST NOT load remote resources other than the logo, and MUST NOT contain scripts,
  stylesheets, web fonts or tracking.
- **Rationale:** Privacy (no read tracking) and deliverability. Clients strip stylesheets and scripts anyway.
- **Source:** #672, ADR-0010 §3

### EML-005 — At most 600 px wide, one column

- **Status:** Active
- **Rule:** The HTML layout MUST NOT exceed 600 px in width and MUST render as a single column.
- **Rationale:** Most members read their email on a phone.
- **Source:** #672, ADR-0010 §3

### EML-006 — Reply-To when a valid address is configured

- **Status:** Active
- **Rule:** When a valid reply-to address is configured (`CONLUZ_MAIL_REPLY_TO`), every email MUST carry it as
  `Reply-To`; otherwise none is sent. An invalid one MUST NOT stop startup: it MUST be reported by one startup
  warning naming the property, never its value.
- **Rationale:** Replies must reach a monitored address that differs from the sender. A mistake in the email
  settings never blocks startup, consistent with the existing SMTP settings, and the value is not logged because it
  is an address.
- **Source:** #672, ADR-0010 §6

## Impossible states

- An email with an HTML body and no plain-text body, or the reverse: prevented by `Email`, which requires both.
- An HTML body built outside the shared layout: every factory renders through `EmailLayout` (EML-002).

## Accepted exceptions

| Exception | Reason | Expires when | Source |
| --- | --- | --- | --- |
| `INVITATION`, `PLATFORM_ADMIN_INVITATION` and `COMMUNITY_ADMIN_CHANGE` show their link as visible text only, with no CTA button and no reason line (EML-002). Their HTML body is their plain-text body laid out as paragraphs, so the footer line "Correo automático de Conluz" appears only in the HTML part (EML-001). | Their copy is written as one block; giving it the structure of the layout is a change of its own | #673 is merged | #672 |

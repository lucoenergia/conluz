# ADR-0010 — Render emails as multipart text and HTML from a shared Thymeleaf layout

- **Status:** Accepted
- **Date:** 2026-12-04
- **Amended:** 2026-12-09 by #673: §3 (the button is not preceded by the plain text's lead sentence, and the notice
  follows the call to action); 2026-12-10 by #679: §2, Context and Consequences (on Spring Boot 4 the Thymeleaf
  auto-configuration is kept out by leaving its module out, not by an exclusion)
- **Deciders:** Víctor Cañizares (product owner, tech lead)
- **Applies to:** `conluz`: transactional email (`domain/shared/email`, `infrastructure/shared/email`,
  `infrastructure/shared/email/layout`, `src/main/resources/email/`) and the four email factories;
  `conluz-web`: the logo it serves at `/email/logo.png`

## Context

The backend sends four transactional emails: `PASSWORD_RESET`, `INVITATION`, `PLATFORM_ADMIN_INVITATION` and
`COMMUNITY_ADMIN_CHANGE`. Until #672 each was a single `text/plain` part. `Email` was a record
`(recipient, subject, body, category)` documented as "a plain-text email", and `SmtpEmailTransport` built a
non-multipart message with `setText(body, false)`. ADR-0002 §1 and §7 record that design. Each factory reads its
copy from `messages_es.properties` (`email.*` keys) and resolves it with a fixed Spanish locale.

Members get these emails mostly on their phones. An unstyled plain-text message carrying a long tokenised link looks
like phishing, and the invitation is the first contact a member has with the platform. If members distrust it, they
never accept the invitation. This has to be fixed before invitations go out in bulk.

Replies to platform emails must reach a monitored address that differs from the sender. That needs a `Reply-To`
header, which the transport could not set.

The visual identity is about to change: a new logo and a redesign of the web. What has to be decided now is the
structure. The later redesign should only have to touch one layout template and one image file.

Two facts about the environment shaped the decision:

- Spring Boot's `ThymeleafAutoConfiguration` is enabled by the presence of Thymeleaf's classes, not by the starter.
  With `thymeleaf-spring6` on the classpath and nothing else, the servlet application gets a `ThymeleafViewResolver`
  and a template resolver for `classpath:/templates/`. Since Spring Boot 4 (#679), that auto-configuration lives in
  its own module, `spring-boot-thymeleaf`, and only applies when that module is on the classpath.
- Email clients differ widely. Many strip `<style>` and `<link>` elements, Outlook on Windows renders with Word's
  engine, and remote images are often blocked until the reader allows them.

## Decision

### 1. Send every email as `multipart/alternative`, plain text first and HTML second

`Email` carries a plain-text body (`body`) and an HTML body (`htmlBody`); both are required. `SmtpEmailTransport`
sends a top-level `multipart/alternative` message: a `text/plain` part, then a `text/html` part, both UTF-8. It
builds the multipart itself, because `MimeMessageHelper`'s multipart modes nest the alternatives inside `mixed` and
`related` parts. A client shows the last alternative it can display. A text-only client, a screen reader set to
plain text, or a spam filter that weighs the text part all still get the full message.

Nothing else about sending changes. The email is still handed over after commit, there is no retry, disabled mode
works as before, and only the category is ever logged (ADR-0002 §1).

### 2. Render both bodies with Thymeleaf, for emails only

`EmailLayout` holds its own `SpringTemplateEngine`, with two class-path resolvers under `email/`: `*.html` in HTML
mode and `*.txt` in TEXT mode. One model (`EmailContent`: title, paragraphs, an optional call to action, an optional
notice, an optional reason) is rendered by both templates, so the two bodies carry the same information.

- The engine is not a bean, and Spring Boot's Thymeleaf module (`spring-boot-thymeleaf`) is not a dependency, so its
  auto-configuration never runs. With it, the REST application would resolve views from templates. On Spring Boot 3,
  `ConLuzApplication` excluded `ThymeleafAutoConfiguration` instead; the class is not on the classpath since Spring
  Boot 4 (#679). `EmailLayoutContextTest` fails if a Thymeleaf view resolver, template engine or template resolver
  becomes a bean.
- In HTML mode every value is escaped (`th:text`, `th:href`); in TEXT mode it is inserted verbatim (`[(...)]`).
  Names entered by admins and members therefore cannot inject markup.
- The dependency is `org.thymeleaf:thymeleaf-spring6`, versioned by the Spring Boot BOM. Neither the starter nor
  Spring Boot's Thymeleaf module is used.

### 3. One shared layout, built for email clients

The HTML layout is made of tables and has these parts:

- a single column at most 600 px wide, on the web theme's `background.surface`;
- a header with the logo and the text "Conluz";
- a title;
- paragraphs at 16 px in `text.body`;
- a call to action. It is a link styled as a button, with its colour on the table cell so that Outlook shows it. The
  same link follows as visible text under "Si el botón no funciona, copia este enlace:". The button's label says
  what the link does, so the sentence that introduces the link in the plain text ("…abre este enlace:") is not shown
  above it: it would point at a link the reader cannot see (#673);
- an optional notice in bold, right after the call to action and before the paragraphs that follow it, so that a
  warning about the link stays next to it; in the plain text it follows the link (#673);
- a footer with the reason line and "Correo automático de Conluz".

Every style is inline and the font is the system font stack. The layout has no `<style>`, `<link>`, script, web
font or tracking.

### 4. The logo is served by conluz-web, with the name beside it

The header loads `{conluz.web.public-url}/email/logo.png` at 48×48 with `alt="Conluz"`, and always shows the text
"Conluz" beside it. If an image is blocked, the header still names the sender. When the public URL is missing or
invalid, no `<img>` is rendered. The logo is the only remote resource.

### 5. Copy stays in the `MessageSource`

The templates hold structure only. The layout's own copy is under `email.layout.*`, and each email's copy is under
its own keys. Each factory resolves its copy with the locale it always used, a fixed Spanish locale, and passes that
locale to the layout, so the layout's copy is in the same language. Translating an email remains a matter of adding
messages.

### 6. An optional `Reply-To` that never blocks startup

`conluz.mail.reply-to` (`CONLUZ_MAIL_REPLY_TO`) is optional:

- a valid address is set as `Reply-To` on every email;
- unset or blank, no header is sent;
- an invalid value does not stop the application. When sending is enabled, it is reported by one startup warning
  that names the variable and never its value, and emails are sent without `Reply-To`. This follows the existing
  "enabled but not configured" warning.

An address is valid by the rule the application already applies to member contact emails (`ContactEmailValidator`).
It must also parse as a strict RFC 822 address, since the header is built from it.

## Alternatives considered

**JMustache.** It is a small library with no Spring integration to exclude. It was rejected for three reasons. It
does not resolve `MessageSource` keys, so a second lookup would have to be written. It does not escape attributes by
context. And because Mustache is logic-less, the line-by-line rendering of the emails not yet migrated would have
moved into Java. Thymeleaf's cost is keeping its auto-configuration out, guarded by a test.

**Java text blocks and `String.format`.** This needs no dependency. It was rejected because every value would need
manual escaping in the HTML body, and one forgotten call would be an HTML injection through a community or person
name. The structure would also be spread across Java strings, where the redesign could not edit it as one file.

**A logo embedded as a CID attachment.** It shows without a remote request and can never 404. It was rejected
because it turns the message into `multipart/related` inside `multipart/alternative` and adds the image's weight to
every email. Several clients also show embedded images as attachments. Replacing the logo would mean a backend
release instead of a web deploy.

**A logo as a `data:` URI.** It needs no request and no attachment. It was rejected because Gmail and Outlook do not
display `data:` images, so most readers would get a broken image.

**Leaving the three other emails in plain text until #673.** This is the smallest change, but the transport would
then need two code paths. Instead they are rendered through the same layout with their current text as paragraphs,
and the gaps (no button, no reason line) are recorded as an accepted exception in `docs/specs/email.md`.

## Consequences

**Positive**

- One template decides how every email looks. The redesign replaces `layout.html` and the logo file, with no Java
  change.
- Escaping is the template engine's default, so a value cannot reach the HTML body unescaped without an explicit
  `th:utext`.
- Replies can be routed to a monitored address without changing the sender.

**Negative**

- A new email MUST be built from `EmailContent` and rendered with `EmailLayout`. It must not build an `Email` with an
  HTML body of its own (EML-002).
- No template may use `th:utext` or `[(...)]` in `layout.html`. Only the text template inserts verbatim (EML-003).
- The HTML layout MUST stay free of `<style>`, `<link>`, scripts, web fonts and images other than the logo (EML-004).
  A visual change must be checked in the email clients listed in #672, not in a browser alone.
- Spring Boot's Thymeleaf module (`spring-boot-thymeleaf`, or `spring-boot-starter-thymeleaf`, which brings it) must
  not become a dependency. Adding it makes the REST application resolve views (#679).
- Until conluz-web serves `/email/logo.png`, recipients see a broken image beside "Conluz".

**Operational**

- `CONLUZ_MAIL_REPLY_TO` is a new optional variable. Leaving it unset keeps the previous behaviour.
- conluz-web should be deployed with `/email/logo.png` before or together with the release containing #672.
- On an instance whose public URL is not reachable from the recipients' network (a tailnet-only preproduction), the
  logo does not load for them; the header still reads "Conluz".

## Revisit if

- The web redesign changes the colours or the logo. The layout and the logo file change, and this decision stands.
- Emails are sent in more than one language. The locale then has to come from the recipient instead of being fixed
  in each factory.
- A client used by a significant share of members renders the layout broken, so that it needs VML or a
  client-specific workaround.
- A further email type needs a layout element that `EmailContent` cannot express.

## References

- #671 (epic), #672, #673 (the three remaining emails), lucoenergia/conluz-web#481 (the logo)
- ADR-0002 (sending after commit, logging only the category)
- `docs/specs/email.md` (EML-001 to EML-006)
- `src/main/java/org/lucoenergia/conluz/infrastructure/shared/email/layout/`
- `src/main/resources/email/layout.html`, `src/main/resources/email/layout.txt`
- `src/main/java/org/lucoenergia/conluz/infrastructure/shared/email/SmtpEmailTransport.java`,
  `EmailConfiguration.java`
- `build.gradle` (`thymeleaf-spring6` without Spring Boot's Thymeleaf module) and
  `src/main/java/org/lucoenergia/conluz/ConLuzApplication.java`

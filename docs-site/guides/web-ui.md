---
tags: [guide]
---

# Web UI

This page tours the management UI bundled into the kailash server — no
separate deployment: the SPA is served at the server root
(`http://<your-host>:48080/`, hash-based routing). It is the same REST API you
call from code, with a login screen in front.

## Signing in

![The sign-in page](../assets/images/ui-login.png)

In the default **local** auth mode, sign in with the username and password of
your kailash account. In **external** auth mode the form is replaced by a
"Sign in with IAM" button that redirects through the configured identity
provider (OIDC). The top-right menu of every page carries the language
switch, a dark-mode toggle, and your profile (own nickname/password) and
sign-out.

What you can open depends on your role: **Slots** and **Snapshots** are for
everyone, and so is the **Instances** page (the backend scopes USER views to
their own tenant); **Categories**, **Users** and **Audit** are ROOT-only — a
USER typing the URL directly is redirected back to Slots (and the API would
answer `403` anyway). The full auth model is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Slots: the landing page

![The slots list](../assets/images/ui-slots.png)

The slots page is where you land after signing in. It lists your slots (ROOT:
everyone's) with search (id / resource / connection URL), filters
(category / status / owner / caller app / caller run), a live TTL countdown
per row, and pagination. Per-row actions, left to right:

- **probe** — a drawer with the slot's health, logs and stats;
- **provision** — apply a seed to an `ALLOCATED` slot (shown only in that
  state);
- **snapshot** — capture the slot into a snapshot (not offered for `FAILED`);
- **credentials** — the credentials dialog: connection URLs (plain keys —
  credential-carrying `Auth` keys are never shown by default), username and
  password, each individually copyable, the password masked until you reveal
  it;
- **history** — the slot's event trail;
- **connectivity test** — runs the slot's health check and reports the result
  (connected, or the failure detail);
- **release** — behind a confirm popover; drops the underlying resource.

## Acquiring a slot from the browser

![The acquire dialog](../assets/images/ui-acquire.png)

**+ Acquire Slot** opens a form that mirrors the acquire API: `callerApp` and
`callerRun` (required audit attribution), the category (only enabled ones are
offered, and `demo` is excluded), the category-specific fields (e.g. PostgreSQL's `schemaSuffix`,
Elasticsearch's `indexSuffix`/`indexConfig`/`templates`), `timeoutSeconds` (1–3600
seconds), and the advanced fields — `precreateResource`, `version`,
`requestedCredentials` and an inline JSON `seed`. Validation happens inline
(required fields, JSON well-formedness) before the request is sent.

## The other pages

- **Instances** — the read-only instance pool view: pick a category, see each
  registered instance's live health, active-slot/capacity counts and resource
  gauges, expand a row for the probe detail.
- **Snapshots** — your snapshots with their source slot and age; restore one
  onto its slot. Deletion is not in the UI — use `DELETE /api/snapshots/{id}`.
  Default baseline snapshots are deleted automatically when their source slot is
  released; template snapshots (`autoDeleteOnRelease: false`) do not cascade and
  require this explicit delete (see
  [Seeds & Snapshots](seeds-and-snapshots.md)).
- **Categories** (ROOT) — every registered category with its enabled state,
  supported versions and sdk version; the toggle hot-switches a category
  (disabling one with active slots is refused with `409`).
- **Users** (ROOT) — create users (password min. 8 chars), change anyone's
  password, delete users (refused with `409` while they own active slots), or
  jump to a user's slots.
- **Audit** (ROOT) — the audit trail, as an event list and as stats.

## What's next

The endpoints behind every screen are documented per client in
[Clients](../clients/index.md) — everything the UI does, your code can do.

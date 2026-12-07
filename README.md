# LnP admin assistant

A chat panel inside the admin console. An admin asks "How do I give an employee a role?" and gets a short answer with a link
to the page. If it can't answer, it offers to email the team. It only reads; it never changes anything.

```
Admin console  →  Panel (JavaScript)  →  Backend (Java)  →  Claude, LnP, Postgres, email
```

## Where is everything?

| I want | Open |
|---|---|
| The UI (one JavaScript file) | [frontend/lpms-assistant.js](frontend/lpms-assistant.js) |
| To see the UI right now | open [frontend/preview.html](frontend/preview.html) in a browser (made-up answers, nothing to install) |
| The APIs (Swagger) | [api/openapi.yaml](api/openapi.yaml), paste it into [editor.swagger.io](https://editor.swagger.io) |
| The code of the APIs | [backend/.../api](backend/src/main/java/org/egov/assistant/api) |
| What the assistant knows (FAQ) | [knowledge/faq.md](knowledge/faq.md) |
| How the assistant must behave | [knowledge/rules.md](knowledge/rules.md), [knowledge/rules-team.md](knowledge/rules-team.md) |
| To deploy it | [Dockerfile](Dockerfile), [deploy/kubernetes.yaml](deploy/kubernetes.yaml) |

## Set it up in 4 steps

**You need:** Docker, a Postgres database, a Claude API key. (Java 21, only if you run it without Docker.)

**1. Make an empty Postgres database**, for example `lpms_assistant`. The tables are created at the first start.

**2. Build and run the backend**

```
docker build -t lpms-assistant .
docker run -p 8080:8080 --env-file .env lpms-assistant
```

Put these in a file called `.env`:

```
LNP_URL=https://your-lnp-host
KEYCLOAK_URL=https://your-lnp-host/keycloak
CLAUDE_API_KEY=your-key
DB_URL=jdbc:postgresql://your-db-host:5432/lpms_assistant
DB_USER=your-user
DB_PASSWORD=your-password
```

`KEYCLOAK_URL` is the part of your Keycloak address before `/realms/`.

It works when `http://localhost:8080/lpms-assistant/actuator/health` says `UP`. For Kubernetes, use
[deploy/kubernetes.yaml](deploy/kubernetes.yaml).

**3. Send `/lpms-assistant` on the console's host to the backend** (the Ingress in `deploy/kubernetes.yaml` does this).

**4. Add the panel to the admin console**

```html
<script src="/lpms-assistant/lpms-assistant.js"></script>
<lpms-assistant id="assistant"></lpms-assistant>
<script>
  const assistant = document.getElementById('assistant');
  assistant.getToken = async () => accessToken;  // the admin's Keycloak access token

  // Help → "Ask the assistant":   assistant.open()
  // Help → "Reach out to us":     assistant.messageTeam()
</script>
```

## The 3 APIs

The panel calls these for you.

| API | What it does |
|---|---|
| `POST /lpms-assistant/chats` | starts a chat |
| `POST /lpms-assistant/chats/{id}/messages` | asks a question; the answer comes word by word |
| `POST /lpms-assistant/reach-out` | emails a message to the team |

## Turn on "Reach out to us" emails

Add these to `.env`. Until then it stays off.

```
MAIL_TO=who-gets-the-messages@example.org
MAIL_FROM=sender@example.org
MAIL_HOST=smtp.example.org
MAIL_PORT=587
MAIL_USER=your-user
MAIL_PASSWORD=your-password
```

## Change what the assistant knows

Edit `knowledge/faq.md`: write `## ` and the question, and the answer under it. The file is read again for every question, so
there is **no rebuild and no restart**.

- Docker: add `-v ./knowledge:/app/knowledge` to `docker run`, then edit the file.
- Kubernetes: run this again after an edit (it takes about a minute to show):
  `kubectl create configmap lpms-assistant-knowledge --from-file=knowledge/ --dry-run=client -o yaml | kubectl apply -f -`

## Why is there a database?

To keep the chats, so the assistant remembers what was said earlier and can send the chat along to the team. It also keeps
the messages sent to the team and the number of Claude tokens used per day. Chats are deleted after 180 days.

## What does it read from LnP, and why?

Always with the logged-in admin's own token, so it sees only what that admin can see.

| LnP call | Why |
|---|---|
| `/ui-access-control/v3/ui/resolve` | to know which **menu pages and buttons** this admin has (not colours or design) |
| `/localization/v3/messages` | to know the **exact words on the screen**, so it says "Users & Access" and not a code |
| `/license/certificate-types` | the services, who can apply, documents, categories, when they went live |
| `/workflow/v3/process/definition` | the steps of a service and who acts at each |
| `/schema` | the form's questions and the inspection checklist |
| `/calculator/calculation/v3`, `/billing/v3/business-services` | the fees and how they are collected |
| `/credential`, `/pdf-v3` | the digital credential's fields, and whether a certificate design exists |
| `/employee/v3/employees` | **how many** staff hold each job; names are never used |

## What is in the backend?

| Folder | What it does |
|---|---|
| `api` | the 3 APIs |
| `login` | checks the admin's Keycloak token (roles `ADMIN`, `SUPERUSER`, `LPMS_SYSTEM_ADMIN`) |
| `chat` | sends the question to Claude, checks the answer, saves the chat |
| `tools` | the 4 things Claude can look up: the console's menu, the list of services, one service's setup, the FAQ |
| `lnp` | calls LnP |
| `safety` | keeps personal details away from Claude, and stops rude messages |
| `mail` | emails the team |

## Other settings (optional)

| Setting | Default | What it does |
|---|---|---|
| `CLAUDE_MODEL` | `claude-haiku-5-5` | which Claude model answers |
| `CONSOLE_LOCALE` | `en_IN` | the language of the console's screen words |
| `DAILY_TOKEN_LIMIT` | `0` (no limit) | most Claude tokens per account per day |
| `QUESTIONS_PER_MINUTE` | `10` | per admin |
| `KEEP_CHATS_DAYS` | `180` | chats older than this are deleted |
| `MAIL_STARTTLS` | `true` | encrypted mail |

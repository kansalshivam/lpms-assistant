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

**You need:** Docker, a Postgres database, a Claude API key. (Java 25, only if you run it without Docker.)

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

It works when `http://localhost:8080/lpms-assistant/actuator/health` says `UP`. For Kubernetes, push the image to
your registry and follow the 3 lines at the top of [deploy/kubernetes.yaml](deploy/kubernetes.yaml).

**3. Send `/lpms-assistant` on the console's host to the backend** (the Ingress in `deploy/kubernetes.yaml` does this).

**4. Add the panel to the admin console**

```html
<script src="/lpms-assistant/lpms-assistant.js"></script>
<lpms-assistant id="assistant"></lpms-assistant>
<script>
  const assistant = document.getElementById('assistant');
  assistant.getToken = async () => accessToken;  // the admin's Keycloak access token
  assistant.setAttribute('console-base', '/license/admin/' + accountId);  // the console's address, for the "Open page" links

  // Help → "Ask the assistant":   assistant.open()
  // Help → "Reach out to us":     assistant.messageTeam()
</script>
```

**Before you open it to sign-ups, limit the Claude cost.** There is no limit by default. Set `DAILY_TOKEN_LIMIT` (it is per
account), and a monthly spend limit on the key in the Claude Console (it covers all accounts together).

## Login (Keycloak)

There is nothing to create in Keycloak: no new client, no new user, no second login. The panel sends the token the admin
already has from the console. The backend checks that:

- the token was signed by a realm of the Keycloak at `KEYCLOAK_URL` (any realm except `master`) and hasn't expired;
- it has one of the realm roles `ADMIN`, `SUPERUSER`, `LPMS_SYSTEM_ADMIN` (in the token: `realm_access.roles`).

The realm's name is the account, so a new account works as soon as its realm exists. An `ADMIN` who also has a role like
`FOOD_LICENCE_RL_service_designer` can ask about the setup of only the services they design.

## If something doesn't work

| You see | Check |
|---|---|
| "The assistant isn't available for this login" (401) | `KEYCLOAK_URL` must be the public address, the same as in the login token (its `iss`, before `/realms/`). The backend must be able to reach it. |
| The same words (403) | the login needs one of the roles `ADMIN`, `SUPERUSER`, `LPMS_SYSTEM_ADMIN` |
| "Messaging the team isn't set up here" (404) | `MAIL_TO`, `MAIL_FROM` and `MAIL_HOST` must all be set |
| It doesn't start | the log names the missing setting, or says the database can't be reached |
| "Couldn't answer just now" | the Claude key and its credit, and that the backend can reach `api.anthropic.com`. The backend's log has the reason. |

## The 3 APIs

The panel calls these for you.

| API | What it does |
|---|---|
| `POST /lpms-assistant/chats` | starts a chat |
| `POST /lpms-assistant/chats/{id}/messages` | asks a question; the answer comes word by word |
| `POST /lpms-assistant/reach-out` | emails a message to the team |

Every field and error is in [api/openapi.yaml](api/openapi.yaml).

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

## What happens when an admin asks a question?

Example: **"How do I give an employee a role?"**

1. The panel sends the question to the backend, with the admin's login token.
2. The backend takes out the personal details it recognises (phone numbers, emails, ID numbers, the admin's own name, names
   written like "applicant Asha Verma") and sends the question to Claude. A name with nothing around it to mark it as a name
   can get through.
3. Claude doesn't know your console, so it asks the backend to look things up:
   - *Which pages does this admin have?* → LnP's menu: there is a page at `/setup/users`.
   - *What is that page called on screen?* → LnP's screen words: "Users & Access".
   - *Is there written help on this?* → `knowledge/faq.md`.
4. Claude writes: "Go to Setup → Users & Access…". The backend checks the numbers in it and adds the link to the page.
5. The panel shows the answer.

## Why does it call these LnP APIs?

So that answers come from your real console and setup, not from guesses. If you rename a page or change a fee in LnP, the
answers follow by themselves. Every call uses the admin's own token, so it sees only what that admin can see, and only reads.

| LnP API | What we take from it | Without it |
|---|---|---|
| `POST /ui-access-control/v3/ui/resolve` | the **menu pages and buttons this admin has**. It is the API that gives a user their menu. The name says "UI", but it has nothing to do with colours or design. It is a POST, but it only reads. | it could send an admin to a page they don't have |
| `GET /localization/v3/messages` | the **words shown on screen**. The menu API gives codes like `LPMS_ADM_NAV_USERS_ACCESS`; this turns them into "Users & Access". | answers would show codes, or wrong button names |
| `GET /license/certificate-types`, and for one service `/{code}`, `/{code}/categories`, `/{code}/deployment-history` | the services: who can apply, documents, categories, when they went live | it couldn't say which services you have |
| `GET /workflow/v3/process/definition/{code}` | the steps of a service and which job acts at each | it couldn't explain the process |
| `GET /schema/{code}/FORM/config`, `GET /schema/{code}/schema` | the form's questions and the inspection checklist | it couldn't explain the form |
| `GET /calculator/calculation/v3/{code}/rules`, `GET /billing/v3/business-services/{code}` | the fees and how they are collected | it couldn't answer fee questions |
| `GET /credential/{code}`, `GET /pdf-v3/{code}/template` | the digital credential's fields, and whether a certificate design exists | it couldn't explain the certificate |
| `GET /employee/v3/employees` | **how many** staff hold each job. Names are never kept or sent to Claude. | it couldn't say "no one is an inspector yet" |

`{code}` is the service, for example `FOOD_LICENCE`. The first two are used for "where is" and "how do I" questions. The rest are called only when the question is about a service.

## Why is there a database?

| Table | What is stored | Why |
|---|---|---|
| `chat` | a random chat ID, the account, the admin's login ID, dates | so a chat opens only for the admin who started it |
| `chat_message` | questions, answers and what was looked up, after personal details are taken out | so "and how do I remove them?" makes sense after the first question |
| `chat_number` | application numbers an admin types, and the stand-in Claude sees instead (`ref-1`, `ref-2`) | so Claude never sees the real number |
| `team_message` | the "Reach out to us" message as typed, the admin's login ID and email, and the chat if there was one | so it isn't lost if the email fails (`mailed_at` stays empty; it isn't sent again by itself), and the team can reply |
| `token_use` | Claude tokens used per account; no person, no text | for the daily limit on Claude use |

Passwords and login tokens are never stored. Chats and team messages are deleted after 180 days (`KEEP_CHATS_DAYS`).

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

## Change the code

You need Java 25. Maven comes with the repo.

```
cd backend
./mvnw test              # the tests; no database or key needed
./mvnw spring-boot:run   # runs it without Docker; set the values from .env as environment variables first
```

## Other settings (optional)

| Setting | Default | What it does |
|---|---|---|
| `CLAUDE_MODEL` | `claude-haiku-5-5` | which Claude model answers |
| `CONSOLE_LOCALE` | `en_IN` | the language of the console's screen words |
| `DAILY_TOKEN_LIMIT` | `0` (no limit) | most Claude tokens per account per day |
| `QUESTIONS_PER_MINUTE` | `10` | per admin, counted in each pod |
| `KEEP_CHATS_DAYS` | `180` | chats and team messages older than this are deleted; `0` keeps them all |
| `MAIL_STARTTLS` | `true` | encrypted mail |
| `KNOWLEDGE_FOLDER` | `../knowledge` (the Docker image sets `/app/knowledge`) | where the `knowledge` files are |

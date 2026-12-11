# clipup — the home for red paper clip trades

A website where people trade a small item up to something big, one swap at a time.
Built with **Play Framework 3 (Java)**.

**What members can do:** sign up with email, list an item with a photo, browse what others
near them have, send and accept offers, chat and set up a meetup, confirm the swap on both
sides, rate each other, report bad listings, reset a forgotten password, and delete their account.

**What admins can do:** review reports, hide a listing, suspend or unsuspend a member,
make someone an admin, and give a member a temporary password. The first account created
on a new site becomes the admin.

---

## Try it in GitHub Codespaces (nothing to install)

1. On this repository's page, click the green **Code** button → **Codespaces** → **Create codespace on main**.
2. Wait 5–10 minutes the first time. Java and sbt install by themselves, then the site starts.
3. ClipUp opens in a new tab. If not, open the **Ports** tab at the bottom and click the globe next to **9000**.

Codespaces uses the built-in database (H2), stored in the `data/` folder of the codespace.
Stop the codespace when you're done (github.com/codespaces → ⋯ → Stop) to save your free hours.

To get changes after an update: open a new terminal in the codespace (the **+** button), type `git pull`, then refresh the page.

---

## Put it online (free)

You need three free accounts. None needs a credit card.

| What | Service | Free plan |
|---|---|---|
| Runs the website | [Render](https://render.com) | Sleeps after 15 minutes with no visitors; the next visit takes about a minute to wake it |
| Stores the data | [Neon](https://neon.com) | PostgreSQL with 1 GB of storage per project |
| Sends emails | [Brevo](https://www.brevo.com) | 300 emails a day |

### 1. Database (Neon)
1. Sign up at neon.com and create a project called `clipup`.
2. Copy the **connection string**. It looks like
   `postgresql://user:password@ep-something.neon.tech/neondb?sslmode=require`

### 2. Email (Brevo) — optional but recommended
1. Sign up at brevo.com.
2. Go to **Senders, domains & dedicated IPs** and add a sender email you own (for example your Gmail). Confirm it from your inbox.
3. Go to **SMTP & API → API keys** and create an API key. Copy it.

Without Brevo the site still works, but emails (confirm email, reset password, offer alerts)
aren't delivered. Admins can see them on the Admin page and pass links on by hand.

### 3. Website (Render)
1. Sign up at render.com with your GitHub account.
2. Click **New → Web Service**, pick this repository. Render sees the `Dockerfile`.
3. Choose the **Free** instance type.
4. Under **Environment variables**, add:

   | Name | Value |
   |---|---|
   | `APPLICATION_SECRET` | any long random text, at least 32 characters |
   | `DATABASE_URL` | the Neon connection string from step 1 |
   | `APP_URL` | your site's address, e.g. `https://clipup.onrender.com` (you'll see it after the first deploy; add it then) |
   | `BREVO_API_KEY` | the Brevo API key (optional) |
   | `MAIL_FROM` | the sender email you confirmed in Brevo (optional) |

5. Click **Create Web Service**. The first build takes about 10 minutes.
6. Open your site and **create your own account first**: the first account becomes the admin.

---

## Run it on your own computer

1. Install **Java 21** ([adoptium.net](https://adoptium.net)) and **sbt** ([scala-sbt.org](https://www.scala-sbt.org/download)).
2. Open a terminal in this folder and run `sbt run`.
3. Open http://localhost:9000

---

## Settings (environment variables)

| Name | What it does |
|---|---|
| `APPLICATION_SECRET` | Signs login cookies. Required when online. |
| `DATABASE_URL` | PostgreSQL address. Empty = built-in H2 database in `data/`. |
| `APP_URL` | Public address of the site, used in email links. |
| `BREVO_API_KEY`, `MAIL_FROM` | Turn on real emails through Brevo. |
| `ADMIN_USERS` | Extra admins, comma separated, e.g. `zain,sara`. |

## Where things are

| File | What it does |
|---|---|
| `public/index.html`, `public/style.css`, `public/app.js` | The page people see |
| `app/services/Store.java` | All the rules: accounts, chains, offers, trades, reviews, admin |
| `app/services/JdbcDocStore.java` | Saving to the database (H2 or PostgreSQL) |
| `app/services/Mailer.java` | Sending emails through Brevo |
| `app/services/ContentRules.java` | Banned and restricted items |
| `app/controllers/ApiController.java` | The web addresses the page talks to (`/api/...`, `/photos/...`) |
| `conf/routes`, `conf/application.conf` | Routes and settings |
| `Dockerfile` | How Render builds and runs the site |

## Good to know

- Passwords are stored hashed (PBKDF2). Email links are single-use and stored only as hashes.
- Eight wrong passwords in a row lock that account's sign-in for 15 minutes.
- Changing or resetting a password signs out every other device.
- Every listing needs a photo. Photos are checked to be real JPEG, PNG or WebP files and kept in the database.
- This design keeps all data in memory and saves each change to the database. It's fast and simple, and suits up to a few thousand members.

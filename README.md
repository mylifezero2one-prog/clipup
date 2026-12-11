# clipup — the home for red paper clip trades

A website where people trade a small item up to something big, one swap at a time.
Built with **Play Framework 3 (Java)**. Version 3.

**What members can do:** sign up with email or Google, list items with photos, browse what others
near them have, send and accept offers, chat and set up a meetup, confirm the swap on both sides,
rate each other, report bad listings, appeal a hidden listing once, upload a profile photo,
buy an ID check for the ✅ Verified badge, and pay for Pro or Max.

**Plans:** Free (1 item, ads) · Pro $1.99/month or $19.99/year (3 items, stats, ads) ·
Max $4.99/month or $49.99/year (5 items, stats, no ads, 1 free boost a month).

**Runs by itself:** there is no admin page. An AI reviewer (Claude) checks every listing,
profile photo, report and appeal. Three reports from different members hide a listing straight
away while it's reviewed. The owner gets one summary email a week.

Every paid or outside service is optional. If a key is missing, that feature simply shows
"coming soon" (or is skipped) and the rest of the site keeps working.

---

## Try it in GitHub Codespaces (nothing to install)

1. Open https://codespaces.new/mylifezero2one-prog/clipup?quickstart=1 and click **Create codespace**.
2. Wait 5–10 minutes the first time. Java and sbt install by themselves, then the site starts.
3. clipup opens in a new tab. If not, open the **Ports** tab at the bottom and click the globe next to **9000**.

Codespaces uses the built-in database (H2), stored in the `data/` folder of the codespace.
Stop the codespace when you're done (github.com/codespaces → ⋯ → Stop) to save your free hours.

To get changes after an update: open a new terminal in the codespace (the **+** button), type `git pull`, then restart the site.

---

## Put it online

Do these in order. Steps 1–3 are enough for a working site; 4–8 add sign-in with Google,
AI checking, payments, ID checks and ads. After each one, add its settings in Render
(**Environment** tab) and the site restarts by itself.

### 1. Database (Neon, free)
1. Sign up at neon.com and create a project called `clipup`.
2. Copy the **connection string** (`postgresql://user:password@ep-....neon.tech/neondb?sslmode=require`).
   Keep it private: it contains the database password. Paste it only into Render, never into a chat.

### 2. Email (Brevo, free: 300 emails a day)
1. Sign up at brevo.com. Under **Senders, domains & dedicated IPs** add a sender email you own and confirm it.
2. Under **SMTP & API → API keys**, create a key.

### 3. Website (Render)
1. Sign up at render.com with your GitHub account. **New → Web Service**, pick this repository (Render uses the `Dockerfile`).
2. Add these environment variables, then **Create Web Service** (the first build takes about 10 minutes):

   | Name | Value |
   |---|---|
   | `APPLICATION_SECRET` | any long random text, at least 32 characters |
   | `DATABASE_URL` | the Neon connection string |
   | `APP_URL` | your site's address, e.g. `https://clipup.onrender.com` (add it after the first deploy) |
   | `BREVO_API_KEY`, `MAIL_FROM` | the Brevo key and the sender email you confirmed |
   | `OWNER_EMAIL` | your own email, for the weekly summary |
   | `LEGAL_NAME` | your real full name (shown on the Terms, Privacy and Contact pages; Paddle checks it matches your Paddle account) |
   | `LEGAL_ADDRESS` | your postal address, e.g. `House 12, Street 3, Gulberg, Lahore, Pakistan` (shown on the Privacy page) |
   | `CONTACT_EMAIL` | the email members and Paddle can write to (if empty, `OWNER_EMAIL` is used) |

   Render's free plan sleeps after 15 minutes without visitors. For a site that takes payments,
   use the cheapest paid instance so webhooks and the AI checks always run.

### 4. Sign in with Google (free)
1. Go to console.cloud.google.com → create a project → **APIs & Services → OAuth consent screen**, fill in the app name and your email.
2. **Credentials → Create credentials → OAuth client ID → Web application.**
   Under **Authorized JavaScript origins** add your `APP_URL` (and your Codespace address if you test there).
3. Copy the **Client ID** into `GOOGLE_CLIENT_ID`.

### 5. AI checking (Anthropic)
1. Sign up at console.anthropic.com, add a little credit, create an API key.
2. Put it in `ANTHROPIC_API_KEY`. (`AI_MODEL` is optional; the default is a small, cheap model.)

Without this key, listings stay up, reports still auto-hide after 3 different members report,
and everything waiting is reviewed once the key is added.

### 6. Payments (Paddle) — paid out to Payoneer
Paddle sells the plans and ID checks for you, handles tax, and pays you monthly
(about 5% + $0.50 per sale; payout once you have $100 or more).
1. Start with the **sandbox** (sandbox-vendors.paddle.com) to test with fake cards.
2. **Catalog → Products**: create
   - "clipup Pro" with two prices: $1.99 monthly and $19.99 yearly
   - "clipup Max" with two prices: $4.99 monthly and $49.99 yearly
   - "ID check" with one one-time price: $1.99
3. **Developer tools → Authentication**: create a **client-side token** and an **API key**.
4. **Developer tools → Notifications**: add a destination `APP_URL/webhooks/paddle`, tick the
   `subscription.*` and `transaction.completed` events, and copy its **secret key**.
5. Set:

   | Name | Value |
   |---|---|
   | `PADDLE_CLIENT_TOKEN` | client-side token (starts with `test_` in the sandbox) |
   | `PADDLE_API_KEY` | API key (used for the "Manage or cancel plan" link) |
   | `PADDLE_WEBHOOK_SECRET` | the notification secret |
   | `PADDLE_PRICE_PRO_MONTHLY`, `PADDLE_PRICE_PRO_YEARLY` | the two Pro price ids (`pri_...`) |
   | `PADDLE_PRICE_MAX_MONTHLY`, `PADDLE_PRICE_MAX_YEARLY` | the two Max price ids |
   | `PADDLE_PRICE_IDCHECK` | the ID check price id |

6. When it works, apply for a live Paddle account (they check your website and identity),
   repeat steps 2–5 there, and add your Payoneer bank details under **Business account → Payouts**.

### 7. ID checks (Didit)
1. Sign up at didit.me. Create a **workflow** with ID document + selfie (liveness) checks.
2. Copy the **API key** and the **workflow id**.
3. Under webhooks, set `APP_URL/webhooks/didit` and copy the **webhook secret**.
4. Set `DIDIT_API_KEY`, `DIDIT_WORKFLOW_ID`, `DIDIT_WEBHOOK_SECRET`.

A purchase gives 2 tries (one free retry). Only an approved check gives the ✅ badge.

### 8. Ads (Google AdSense)
1. Apply at adsense.google.com with your live site address and wait for approval.
2. Create a **display ad unit**. Set `ADSENSE_CLIENT` (`ca-pub-...`) and `ADSENSE_SLOT` (the unit id).
3. AdSense pays by wire transfer to your bank.

Ads show every 6 listings on Discover and once at the bottom of My chain, only for Free and Pro.
Never in offers, chats, sign-up, settings or payment pages.

---

## Run it on your own computer

1. Install **Java 21** ([adoptium.net](https://adoptium.net)) and **sbt** ([scala-sbt.org](https://www.scala-sbt.org/download)).
2. Open a terminal in this folder and run `sbt run`.
3. Open http://localhost:9000

## Where things are

| File | What it does |
|---|---|
| `public/index.html`, `public/style.css`, `public/app.js` | The page people see |
| `public/lib/` | Photo checker (nsfwjs) and photo cropper (cropperjs), with their licenses |
| `app/services/Store.java` | All the rules: accounts, chains, plans, offers, trades, reviews, moderation |
| `app/services/AiJudge.java` | The AI reviewer (Anthropic API) |
| `app/services/Paddle.java`, `Didit.java`, `GoogleAuth.java` | Payments, ID checks, Google sign-in |
| `app/services/JdbcDocStore.java` | Saving to the database (H2 or PostgreSQL) |
| `app/services/Mailer.java` | Sending emails through Brevo |
| `app/services/ContentRules.java` | Banned and restricted items |
| `app/controllers/ApiController.java` | The web addresses the page talks to (`/api/...`, `/photos/...`, `/webhooks/...`) |
| `conf/legal/` | Text of the public Terms, Privacy, Refund, Contact and Pricing pages |
| `conf/routes`, `conf/application.conf` | Routes and settings |
| `Dockerfile` | How Render builds and runs the site |

## Good to know

- Passwords are stored hashed (PBKDF2). Email links are single-use and stored only as hashes.
- Payment and ID-check webhooks are checked with their signatures, and each event is used only once.
- clipup never stores ID photos; Didit does the check and sends back only the result.
- Photos are checked in the browser before upload, then again by the AI reviewer.
- Data from version 2 is moved to the new format automatically on first start.
- All data is kept in memory and every change is saved to the database. It suits up to a few thousand members.

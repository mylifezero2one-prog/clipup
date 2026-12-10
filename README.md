# clipup — the home for red paper clip trades

Your ClipUp design, now as a real website built with **Play Framework 3 (Java)**.
People create accounts, list items, send offers to each other, chat, set up meetups,
confirm trades on both sides, and leave reviews. Everything is saved on the server.

## Easiest: run it in GitHub Codespaces (nothing to install)

1. Open this repository on github.com.
2. Click the green **Code** button → **Codespaces** tab → **Create codespace on main**.
3. Wait 5–10 minutes the first time. Java and sbt install by themselves, then the site starts.
4. A browser tab opens with ClipUp. If it doesn't, open the **Ports** tab at the bottom and click the globe icon next to port 9000.

Codespaces is free for about 60 hours a month on a personal GitHub account. Stop it when you're done (github.com/codespaces → ⋯ → Stop).

## Run it on your computer (Windows, Mac or Linux)

1. **Install Java 21** — download "Temurin 21 (LTS)" from https://adoptium.net and install it.
2. **Install sbt** (the tool that builds Play apps) — from https://www.scala-sbt.org/download
   (on Windows, use the `.msi` installer).
3. **Unzip** this folder somewhere, for example `Documents\clipup`.
4. **Open a terminal in the folder**
   - Windows: open the folder, click the address bar, type `cmd`, press Enter.
   - Mac: right-click the folder → New Terminal at Folder.
5. Type this and press Enter:
   ```
   sbt run
   ```
   The first time takes several minutes (it downloads Play). Wait for
   `Server started, use Enter to stop`.
6. Open **http://localhost:9000** in your browser. Create an account and start your chain.

To try trading with yourself, open a second browser (or a private window), make a second
account, and send offers between the two.

To stop the server, press **Enter** (or Ctrl+C) in the terminal.

## Where things are

| File | What it does |
|---|---|
| `public/index.html`, `public/style.css`, `public/app.js` | The page people see (same design as before) |
| `app/services/Store.java` | All the rules: chains, offers, trades, reviews, saving |
| `app/services/ContentRules.java` | Banned and restricted items (checked on the server too) |
| `app/services/Bots.java` | The 12 demo traders (maya_swaps, lulu…) so Discover isn't empty |
| `app/controllers/ApiController.java` | The web addresses the page talks to (`/api/...`) |
| `conf/routes` | Which address goes to which code |
| `conf/application.conf` | Settings |
| `data/clipup.json` | Created when you run it: every user, chain, offer and chat |

## Good to know

- **Passwords** are stored hashed (PBKDF2), never as plain text.
- **Phone verification is a demo**: the code is shown on screen. To send real SMS,
  connect a provider (e.g. Twilio) in `verifySend` inside `Store.java`.
- **Demo traders** answer automatically (accept offers, confirm meetups, reply).
  When you have real users, delete the `Bots.seed(d);` line in `Store.java`.
- Data is kept in one JSON file. That's fine for a small site (hundreds of users).
  For a big site, move to a database (Play works well with PostgreSQL).
- **Backups**: copy `data/clipup.json` regularly.

## Putting it online

1. Build a production package:
   ```
   sbt dist
   ```
   This creates `target/universal/clipup-1.0.zip`.
2. On your server, unzip it and start it with a secret key (any long random text):
   ```
   APPLICATION_SECRET="a-long-random-string-at-least-32-characters" CLIPUP_DATA=/var/clipup/clipup.json ./clipup-1.0/bin/clipup -Dhttp.port=80
   ```
   On Windows use `bin\clipup.bat` and `set APPLICATION_SECRET=...` first.
3. Point your domain at the server. Use HTTPS (most hosts or Cloudflare do this for you).
   Then in `conf/application.conf`, change `play.filters.hosts.allowed = ["."]`
   to your domain, e.g. `["clipup.pk"]`.

Any host that runs Java works (a small VPS, Railway, Render, Fly.io…). Make sure the data
file is on a disk that persists between restarts.

## If something goes wrong

- `sbt: command not found` → sbt isn't installed, or close and reopen the terminal.
- An error mentioning a **version** while downloading → copy the error and ask for help;
  usually one version number in `project/plugins.sbt` or `build.sbt` needs changing.
- `Address already in use` → something else uses port 9000. Run `sbt "run 9001"` and open
  http://localhost:9001.

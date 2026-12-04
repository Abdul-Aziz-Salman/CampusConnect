# CampusConnect

A web app where students and teachers find study partners, project teammates, clubs and research partners.
Written in plain Java (no framework, no libraries) with the JDK's built-in `HttpServer`. The page is plain HTML, CSS and JavaScript, and it can be installed on a phone as a PWA.

## Features

- **Unified Messenger:** Public Chat, joined-group chats and account-to-account Direct Messages appear in one conversation inbox, with per-conversation unread counts. Group messages are restricted to members; DMs are visible only to their two participants.
- **Smooth responsive UI:** animated page transitions, interactive buttons/cards, and a campus-photo background with a subtle blue overlay across the signed-in experience.
- **Accounts:** sign up and log in with a username and password.
- **Discover and People:** Discover shows published campus posts. People lists registered accounts and profile skills; start a real DM from a member card.
- **Skill gap:** which skills a post needs that you don't have, and who has them.
- **Badges and XP**, and **CampusBot**, which answers questions like "Who knows Python?".
- **Profiles:** account-based profiles with CSE skill presets/custom skills, interests, bio, university, department, study year, profile photo, social links and profile completion. Account settings support password changes. Posts require at least one required skill.
- **Saved data:** account profiles, accounts, posts, memberships and chats can be saved to a JSON file or durable Supabase Postgres JSONB storage.

## Run it on your computer

You need Java 17 or newer. On Windows, double-click `run.bat` to compile and start the app, or use the commands below in the VS Code terminal.

```
mkdir out
javac -d out -sourcepath src/main/java src/main/java/com/campusconnect/Main.java
java -cp out com.campusconnect.Main
```

Open http://localhost:8080 (only your computer can reach it). Add a port number at the end for another port, for example `... com.campusconnect.Main 9000`.

Run the tests:

```
javac -cp out -d out -sourcepath src/test/java src/test/java/com/campusconnect/Tests.java
java -cp out com.campusconnect.Tests
```

## Put it online (Docker)

```
docker build -t campusconnect .
docker run -p 8080:8080 -v campus-data:/app/data campusconnect
```

Any host that runs Docker works (Render, Railway, Fly.io). The host sets `PORT`, which switches the server to online mode.

| Setting | What it does |
|---|---|
| `PORT` | Set by the host. Its presence turns on online mode (listens on all addresses). |
| `DATA_FILE` | Where accounts and projects are saved. Default `data/campusconnect.json` (`/app/data/...` in Docker). |
| `ALLOWED_HOST` | Optional. Your domain (for example `campus.example.com`). Other `Host` headers are refused. |
| `SUPABASE_URL` | Optional. Supabase project URL, e.g. `https://xxxx.supabase.co`. Enables durable database storage. |
| `SUPABASE_SERVICE_ROLE_KEY` | Optional. Supabase service-role key. Server-only secret; never put it in browser code or GitHub. |

**Keep the data between restarts:** either mount a persistent disk at `/app/data`, or configure Supabase. For Supabase, run `database/supabase.sql` in the Supabase SQL Editor, then set `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` in the hosting provider. Supabase is preferred for Render services without a persistent disk. The service-role key must remain server-side.

**HTTPS:** the host's proxy provides it. The server reads `X-Forwarded-Proto` to mark cookies `Secure` and send HSTS. It assumes exactly one proxy in front of it (true for Render, Railway and Fly.io).

## Project layout

```
src/main/java/com/campusconnect/
    Main.java        starts the server
    util/            Json, JsonSerializable, CampusException
    model/           Person, Student, Teacher, Post, PostType, ChatMessage, Request
    service/         Project, Accounts, SupabasePersistence, CampusStore, CampusBot, SessionManager (the rules)
    web/             ApiHandler, StaticHandler, ProjectApi, Http, RateLimiter (HTTP layer)
src/test/java/   Tests.java (self-checking tests, no libraries)
web/             index.html, service worker, manifest, icons (served as-is)
docs/            REPORT.md (course report) and UML.md (class diagram)
```

## Security notes

- Passwords: PBKDF2-HMAC-SHA256 with a random salt. Eight wrong logins lock the account for ten minutes.
- Cookies: `HttpOnly`, `SameSite=Strict`, and `Secure` on HTTPS.
- The server checks `Host` and `Origin`, accepts only JSON for changes, and limits request size and JSON depth.
- Rate limits per IP address (all requests, changes, sign-ins) and per user (chat messages).
- The members-only chat rule is enforced on the server, not in the browser.
- Security headers: CSP, `X-Frame-Options`, `nosniff`, `Referrer-Policy`, HSTS on HTTPS.

## Known limits and next steps

- Supabase persistence is optional until the two server environment variables are configured and the SQL schema has been created.
- No password reset or email verification yet.
- The current project build uses plain `javac`; there is no Maven/Gradle dependency management yet.
- Push notifications, connection requests/approval, full moderation tools and richer account settings remain future work. Saved posts and one-click report submissions are available; reports still need a moderator review workflow.


## Latest interface update

- Discover shows published campus posts only; the Public Chat is no longer a Discover item.
- Chat is a Messenger-style inbox for Public Chat, joined-group conversations and real account-to-account DMs.
- Group chat membership and DM participant checks are enforced by the Java backend.
- People lists registered accounts and displays saved profile details and skills; the Message action opens a real DM thread.
- Profiles are saved per account and include CSE skill presets/custom skills, interests, bio, university, department, year, social links and an optional uploaded photo.
- Creating a post requires at least one required skill and supports a deadline.
- Use the SQL file and environment variables above to enable durable Supabase storage on hosts with ephemeral filesystems.

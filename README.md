# BRACU Student Hub

Android app (Kotlin, XML views, Material 3) + Ktor/Exposed backend on PostgreSQL.

```
app/      Android app  (package com.bracu.studenthub, min SDK 26)
server/   Ktor backend (Exposed ORM, JWT auth, bcrypt)
Dockerfile, .github/workflows/android.yml
```

## Features so far
- Registration (BRACU email only, role always `student`) and login (bcrypt + 7-day JWT stored encrypted on the device)
- Course Resources: pick one of your courses, see Lecture Slides / Lab Materials / Past Questions. Any `https://` link works (YouTube, Drive, OneDrive, GitHub...) and opens in the matching app
- Upcoming Deadlines: official events for your courses plus your own personal reminders (add / delete)
- My Courses: choose the courses you take in the active semester (Fall 2026)
- Light / Dark / System theme switch (Profile tab). Dark is the default.
- Admin API (no admin screens yet): create courses, publish resources, create official events
- Not built yet: Faculty Reviews, admin screens, forgot password, push notifications

## 1. Put the code in your repo
Unzip this folder over your repo (overwrite everything; your existing `gradle/wrapper/gradle-wrapper.jar` and `gradlew` files are kept),
then commit and push. Do **not** delete your `gradlew` / `gradlew.bat` / `gradle-wrapper.jar`.

## 2. Database (Neon)
1. Create a free project at neon.tech.
2. Copy the connection string (`postgresql://user:password@host/dbname?sslmode=require`).
The server creates all tables on first start and seeds an admin, 8 courses, sample resources and events.

## 3. Backend (Render)
1. Render dashboard > New > Web Service > connect this GitHub repo.
2. Runtime: **Docker** (it uses the `Dockerfile`). Instance type: Free.
3. Environment variables:

| Name | Value |
| --- | --- |
| `DATABASE_URL` | the Neon connection string |
| `JWT_SECRET` | any long random string |
| `ADMIN_EMAIL` | e.g. `admin@g.bracu.ac.bd` (default) |
| `ADMIN_PASSWORD` | your admin password (default `Admin@12345`, change it!) |
| `ALLOWED_EMAIL_DOMAIN` | optional, default `g.bracu.ac.bd` |

4. Health check path: `/health`. When deployed, note the URL, e.g. `https://bracu-student-hub.onrender.com`.

The free tier sleeps after ~15 minutes idle. Open the app once before a demo; the first request can take up to a minute.

## 4. APK on every commit (GitHub Actions)
1. GitHub repo > Settings > Secrets and variables > Actions > **Variables** > New repository variable
   `API_BASE_URL` = `https://<your-service>.onrender.com/`
2. Push a commit (or Actions > "Build debug APK" > Run workflow).
3. Open the run, download the artifact **bracu-student-hub-debug-apk**, unzip it, and copy `app-debug.apk` to your phone.
4. On the phone allow "Install unknown apps" for your file manager/browser, then tap the APK.

Each CI build is signed with a fresh debug key, so **uninstall the old app before installing a newer APK**.

## Run locally (optional)
Server (needs a Postgres database, e.g. the Neon one):
```
# macOS / Linux
DATABASE_URL="postgresql://..." ./gradlew :server:run
# Windows PowerShell
$env:DATABASE_URL="postgresql://..."; .\gradlew :server:run
```
App on the emulator talking to that server: build with `-PBASE_URL=http://10.0.2.2:8080/`
(or set the `BASE_URL` environment variable before starting Android Studio).
Without either, the app uses the placeholder `https://CHANGE-ME.onrender.com/`.

## Admin API (until admin screens exist)
Log in as the admin to get a token, then send it as `Authorization: Bearer <token>`:
```
POST /api/auth/login        {"email":"admin@g.bracu.ac.bd","password":"..."}
POST /api/admin/courses     {"code":"CSE 111","name":"Programming Language I","credit":3.0,"department":"CSE"}
POST /api/admin/resources   {"courseId":1,"title":"Week 3 slides","fileUrl":"https://...","resourceType":"lecture_slide"}
POST /api/admin/events      {"courseId":1,"title":"Quiz 2","eventDate":"2026-12-20T10:00:00+06:00","eventType":"quiz"}
```
`resourceType` is one of `lecture_slide`, `lab_material`, `past_question`, `other`.
The seeded resources are placeholder links; replace them with real material.

## API summary
`POST /api/auth/register|login`, `GET /api/courses`, `GET /api/me/courses`, `POST|DELETE /api/me/courses/{id}`,
`GET /api/resources?courseId=`, `GET|POST /api/events`, `DELETE /api/events/{id}`, `/api/admin/*`.

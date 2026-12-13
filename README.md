# CampusConnect

CampusConnect is a campus networking web application for students and teachers. It helps members discover study partners, project teammates, research collaborators and campus groups, then communicate through chat and audio/video calls.

The backend is written in **Java 17 using the JDK's built-in HTTP server and HTTP client**. The browser interface uses **HTML, CSS and JavaScript**. The project does not require Spring Boot or a third-party Java framework.

## Main features

- **Student and teacher accounts:** register, sign in, sign out, and manage account details.
- **Profiles:** add university, department, study year or designation, skills or expertise, interests or research areas, bio, profile photo and social links.
- **Discover:** browse campus opportunities such as study groups, projects, research, clubs and other posts.
- **Join requests and group management:** request to join a group, let its owner approve or reject requests, manage members and use a members-only group chat.
- **Connections:** send and manage connection requests and view connected members.
- **Messenger:** use the public chat, direct messages and group conversations in one place.
- **Audio and video calls:** use browser WebRTC. The Java backend handles call setup messages; it does not carry the audio or video stream.
- **File sharing:** share supported attachments in direct messages and group chats through a private Supabase Storage bucket.
- **Saved posts and moderation:** save posts, submit reports and provide admin tools for account and post moderation.
- **CampusBot:** a simple rule-based helper that searches available campus information; it is not an external AI model.
- **Installable web app:** the web manifest and service worker provide Progressive Web App support.

## How the application works

1. The browser loads the pages and assets from the **web/** folder.
2. JavaScript sends requests to the Java backend using **fetch()** and receives JSON responses.
3. **Main.java** starts the HTTP server and connects two handlers:
   - **StaticHandler** serves the website files.
   - **ApiHandler** receives requests whose URL starts with **/api/**.
4. **ApiHandler** checks the request, applies limits and sends current application API requests to **ProjectApi**.
5. **ProjectApi** applies the application rules, works with service classes and returns JSON.
6. When data changes, **ProjectApi** saves the application state to a local JSON file or to Supabase, depending on the server configuration.

Some older/demo API routes still use **CampusStore** through **SessionManager**. The main account-based features use **ProjectApi**.

## Technology

| Part | Technology | Purpose |
|---|---|---|
| Backend | Java 17 | Application rules, accounts, APIs and data handling |
| HTTP server | JDK HttpServer | Receives browser requests |
| HTTP client | JDK HttpClient | Communicates with Supabase |
| Frontend | HTML, CSS and JavaScript | Pages, styling and browser interactions |
| Data exchange | JSON | Browser and Java communicate using JSON |
| Database | Supabase Postgres with JSONB | Optional durable application-state storage |
| File storage | Supabase Storage | Private file attachments |
| Calling | WebRTC + STUN/TURN | Browser-to-browser audio and video |
| Deployment | Docker | Packages the Java app and web files |
| Hosting | Render or another Docker host | Runs the deployed application |

## Project structure

~~~text
CampusConnect/
├── .github/
│   └── workflows/ci.yml       # Automatic compile and test checks
├── database/
│   └── supabase.sql           # Supabase state table and access rules
├── docs/
│   ├── REPORT.md              # Project report
│   └── UML.md                 # UML documentation
├── src/
│   ├── main/java/com/campusconnect/
│   │   ├── Main.java          # Starts the HTTP server
│   │   ├── model/             # Person, Student, Teacher, Post, etc.
│   │   ├── service/           # Accounts, Project, calls, storage and other services
│   │   ├── util/              # JSON helpers and custom exception
│   │   └── web/               # HTTP handlers, API routes and request utilities
│   └── test/java/com/campusconnect/
│       └── Tests.java         # Java tests
├── web/
│   ├── index.html             # Main interface, CSS and browser JavaScript
│   ├── onboarding.html        # Onboarding page
│   ├── sw.js                  # Service worker
│   ├── manifest.webmanifest   # PWA information
│   ├── assets/                # Images and other web assets
│   └── icons/                 # App icons
├── Dockerfile                 # Builds and runs the application
├── .dockerignore              # Files excluded from Docker build
├── .gitignore                 # Files excluded from Git
├── DATA_SAFETY.md             # Data persistence and safety notes
├── README.md                  # This file
├── run.bat                    # Compile and run on Windows
└── test.bat                   # Compile and run tests on Windows
~~~

### Important Java classes

| File | Responsibility |
|---|---|
| Main.java | Creates the server, registers handlers and starts listening for requests. |
| ApiHandler.java | Checks API requests, reads JSON, applies request limits and forwards requests. |
| ProjectApi.java | Main application API: accounts, profiles, posts/groups, connections, messenger, calls, files, admin and saving state. |
| StaticHandler.java | Sends HTML, CSS, JavaScript, images and other static files to the browser. |
| Http.java | Common HTTP checks, cookies, response headers and JSON responses. |
| RateLimiter.java | Limits how frequently clients can make certain requests. |
| Accounts.java | Registration, login, password changes, sessions and account permissions. |
| Project.java | A campus group/post, including its owner, members, join requests and group messages. |
| CallManager.java | Stores temporary call state and passes WebRTC signaling messages between call participants. |
| SupabasePersistence.java | Loads and saves the application state through Supabase's REST API. |
| SupabaseStorage.java | Stores and retrieves private file attachments in Supabase Storage. |
| CampusBot.java | Searches campus data using simple keyword matching. |
| CampusStore.java / SessionManager.java | Support older session-based and demo API routes. |
| Json.java | Parses JSON and converts Java data to JSON text. |
| JsonSerializable.java | Interface for model classes that can produce JSON. |
| CampusException.java | Application exception that can carry an HTTP status code. |

## Run locally

You need **Java 17 or newer**.

On Windows, double-click **run.bat**, or run these commands from the project folder:

~~~bash
mkdir out
javac -d out -sourcepath src/main/java src/main/java/com/campusconnect/Main.java
java -cp out com.campusconnect.Main
~~~

Then open:

~~~text
http://localhost:8080
~~~

To use another port, pass it as an argument, for example:

~~~bash
java -cp out com.campusconnect.Main 9000
~~~

Run the tests:

~~~bash
javac -cp out -d out -sourcepath src/test/java src/test/java/com/campusconnect/Tests.java
java -cp out com.campusconnect.Tests
~~~

On Windows, **test.bat** can also be used.

## Build and run with Docker

~~~bash
docker build -t campusconnect .
docker run -p 8080:8080 -v campus-data:/app/data campusconnect
~~~

Open **http://localhost:8080**.

The Dockerfile uses a Java 17 JDK image to compile the source, then a smaller Java 17 JRE image to run the compiled application. The container runs as a non-root user.

## Server environment variables

Set these in the hosting provider's environment-variable settings. Do not put secrets in browser code or commit them to Git.

| Variable | Purpose |
|---|---|
| PORT | Port supplied by the hosting platform. Its presence makes the server listen for external traffic. |
| DATA_FILE | Local JSON save-file path. The Docker default is /app/data/campusconnect.json. |
| ALLOWED_HOST | Optional allowed domain, such as campus.example.com. |
| SUPABASE_URL | Supabase project URL. Enables Supabase database and file-storage access. |
| SUPABASE_SERVICE_ROLE_KEY | Server-only Supabase key. Never expose it in frontend JavaScript or GitHub. |
| METERED_APP_DOMAIN | Optional Metered app domain, used to request TURN credentials. |
| METERED_TURN_API_KEY | Optional server-only Metered API key. |
| METERED_ICE_SERVERS_JSON | Optional complete ICE-server JSON array. When set, it is used instead of requesting credentials dynamically. |
| CAMPUSCONNECT_BOOTSTRAP_SUPERADMIN | Set to salman before the first registration to allow the first account named salman to become the initial super administrator. |

### Keep data after redeployment

A container's local filesystem may be temporary. To keep application data, use either:

- A persistent disk mounted at **/app/data**, or
- Supabase database storage.

For Supabase database storage:

1. Run **database/supabase.sql** in the Supabase SQL Editor.
2. Set **SUPABASE_URL** and **SUPABASE_SERVICE_ROLE_KEY** on the hosting service.
3. Keep the service-role key private and server-side.

The application stores its main state in the **data** JSONB column of one row in **campusconnect_state**.

For file sharing, create a **private** Supabase Storage bucket named **campusconnect-files**. The backend accesses it using the server-side key and checks the user's access before returning an attachment.

## WebRTC calls

The browser uses WebRTC to request microphone/camera access and establish the audio/video connection. The browsers exchange setup information called an **SDP offer**, **SDP answer** and **ICE candidates**.

CampusConnect's Java backend and **CallManager** pass those setup messages between the two participants. They do not carry the actual audio/video stream.

STUN helps browsers discover network connection information. TURN relays media when a direct connection cannot be made. Metered can provide TURN server configuration and temporary credentials. The Metered API key stays on the Java server; the browser receives only the ICE-server configuration it needs.

Calls are temporary session data and are not part of the saved application database state.

## Security measures

The project includes several security protections:

- **Password storage:** passwords are not stored as plain text. The backend uses PBKDF2-HMAC-SHA256 with a random salt.
- **Login protection:** eight failed attempts trigger a ten-minute account lockout. Login requests are also rate-limited by IP address.
- **Sessions:** protected operations require a valid session. Session cookies use HttpOnly and SameSite=Strict; Secure is added when HTTPS is detected.
- **Request checks:** the backend checks the request host and browser origin, restricts HTTP methods and validates request data.
- **Rate limits and size limits:** the backend limits request frequency and caps JSON and file-upload sizes.
- **Authorization:** group owners control join requests and membership; only members can read or write group chat; only call participants can control a call.
- **Response headers:** the server sends headers such as Content-Security-Policy, X-Frame-Options, X-Content-Type-Options and Referrer-Policy. HSTS is sent when HTTPS is detected.
- **Database access:** Supabase Row Level Security is enabled on the state table, and direct access for anonymous and authenticated client roles is revoked. The application uses its server-side key.

These are implemented safeguards, not a claim that any application is completely secure. Keep server secrets private and keep dependencies, hosting configuration and code reviewed.

## Current limitations

- Supabase persistence works only after the database schema and server environment variables are configured.
- Student/Teacher is a selected account category; selecting Teacher alone does not independently verify a person's university identity.
- Calls require a working browser microphone/camera permission and suitable STUN/TURN network connectivity.
- Calls are temporary and are removed after their retention period.
- The backend uses a single JSONB application-state record rather than separate relational tables for each application feature.
- The project currently uses direct javac commands rather than Maven or Gradle.

## Continuous integration

The GitHub Actions workflow in **.github/workflows/ci.yml** runs when code is pushed or a pull request is opened. It sets up Java 17, compiles the application, compiles and runs the Java tests, and checks the inline browser JavaScript syntax.

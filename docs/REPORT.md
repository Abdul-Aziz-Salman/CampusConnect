# CampusConnect: project report (OOP course)

## 1. What it is
A web app where students and teachers find study partners, project teammates, clubs and research partners.
The backend is written in Java 17 without a third-party framework. The server uses the JDK's built-in HttpServer and HttpClient. The page uses HTML, CSS and JavaScript.

## 2. Main features
- **Accounts and profiles:** users can register and log in, choose a student or teacher account category, and maintain profiles with skills, interests and academic information.
- **Discover and People:** members can browse campus posts and other members to find possible teammates and collaborators.
- **Messenger:** public chat, direct messages and group conversations are available. Group messages are restricted by server-side membership checks.
- **Project and group collaboration:** members can create study, project, research, club and opportunity posts. Owners can manage join requests and group membership.
- **Skill gap:** shows which skills a post needs that you don't have, and who in the app has them.
- **Badges and XP:** activity such as posts, joins and connections can contribute to the user's progress.
- **CampusBot:** answers questions such as "Who knows Python?" using keyword matching against campus data; it is not an external AI model.
- **Audio and video calls:** browser WebRTC is used for real-time calls. The Java backend handles call signaling, not the audio/video stream.
- **File sharing:** supported attachments can be shared in direct messages and group chats through private Supabase Storage.
- **Installable (PWA):** can be added to a phone's home screen.
- **Data save:** the main application state is saved to a local JSON file or, when configured, to Supabase Postgres as a JSONB document. The application loads saved state on startup and saves changes periodically.

## 3. OOP concepts used
| Concept | Where |
|---|---|
| Abstraction | Person is abstract (getRole() has no body) |
| Inheritance | Student and Teacher extend Person |
| Polymorphism | getRole(), getYear() and toJson() behave differently for Student and Teacher |
| Encapsulation | private fields and controlled public methods; for example, Person provides getters and Project.post() refuses non-members |
| Interface | JsonSerializable, implemented by Person, Post and ChatMessage |
| Enum | PostType |
| Custom exception | CampusException carries an HTTP status |
| Collections | ArrayList, LinkedHashSet, HashMap, HashSet and LinkedHashMap (also used as a small LRU cache in SessionManager) |
| Composition | CampusStore owns people, posts and messages; ProjectApi owns Accounts, Project and other service objects |

## 4. How it is built
Main starts the server and registers StaticHandler and ApiHandler. StaticHandler serves the website files. ApiHandler receives /api/... requests, checks them and forwards the main account-based application routes to ProjectApi. ProjectApi handles accounts, profiles, projects, connections, messenger, calls, file operations, administration and application-state persistence.

Some older/demo API routes still use a per-visitor CampusStore managed by SessionManager. This is a legacy route path, separate from the main account-based features handled by ProjectApi.

The code is split into packages util, model, service and web. A class diagram is in UML.md.

## 5. Security
- Passwords are hashed with PBKDF2-HMAC-SHA256 and a random salt; they are never stored as plain text.
- Eight wrong logins lock an account for ten minutes.
- Cookies are HttpOnly and SameSite=Strict; they are also marked Secure on HTTPS.
- The server checks the Host and Origin headers and only accepts JSON for JSON-based changes.
- The members-only chat rule is checked on the server, so the browser cannot skip it.
- Request bodies, JSON nesting, message lengths and file sizes are limited.
- Rate limits apply per IP address for general requests, changes and sign-ins, and per user for chat messages (RateLimiter).
- The server sends CSP, X-Frame-Options, nosniff, Referrer-Policy and HSTS headers on HTTPS.
- Visitor ids for the legacy session-based routes are issued by the server, so a made-up cookie value is ignored.
- Supabase credentials are configured on the server and must not be exposed in browser code.

## 6. Testing
java -cp out com.campusconnect.Tests runs **69 checks** covering JSON parsing and limits, rate limiting, Origin validation, accounts and login lockout, project membership and chat permissions, API workflows, saving and loading data, and OOP model behavior. The running server was also tested with curl (including cookie flags, blocked Origin and Host, size limits and rate limits).

## 7. Limits and future work
- Passwords can't be reset, and there is no email verification.
- The main application state is stored as one JSON document: either a local JSON file or a Supabase Postgres JSONB record. On hosts with temporary filesystems, durable storage requires Supabase or a persistent disk.
- The application currently uses direct javac commands rather than Maven or Gradle.
- Not built yet: free-time matching, meetup-spot voting, Bangla language switch and push notifications.

## Post-based team chat integration

CampusConnect treats a Project, Research call, Study Group, Club and Opportunity as a shared campus post. A post is created from the Discover page and stored by the Java backend. The owner is automatically a member. A visitor must join that particular post before the chat composer and message history are made available. The backend checks membership for every group message request, so hiding the chat in the browser is not the only security control. Leaving a post removes chat access, and deleting a post is restricted to its owner.

Group conversations are also available through the unified Messenger interface. Animated transitions and responsive card/button feedback are used for navigation and interaction.

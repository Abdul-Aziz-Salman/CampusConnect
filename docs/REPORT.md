# CampusConnect: project report (OOP course)

## 1. What it is
A web app where students and teachers find study partners, project teammates, clubs and research partners.
It is written in Java (no framework). The server uses the JDK's built-in `HttpServer`. The page is plain HTML, CSS and JavaScript.

## 2. Main features
- **Project chat:** each project is a folder. Only its members can read or write in its chat. Chat is the first tab.
- **Accounts:** sign up and log in with a username and password.
- **Discover and People:** posts, students and teachers, with a **match %** based on shared skills and interests.
- **Skill gap:** shows which skills a post needs that you don't have, and who in the app has them.
- **Badges and XP:** worked out from what you do (posts, joins, connections).
- **CampusBot:** answers questions such as "Who knows Python?" using the data on the board.
- **Installable (PWA):** can be added to a phone's home screen.
- **Data save:** accounts, projects and messages are saved to a JSON file (every two seconds after a change, and on shutdown) and loaded on start.

## 3. OOP concepts used
| Concept | Where |
|---|---|
| Abstraction | `Person` is abstract (`getRole()` has no body) |
| Inheritance | `Student` and `Teacher` extend `Person` |
| Polymorphism | `getRole()`, `getYear()` and `toJson()` behave differently for `Student` and `Teacher` |
| Encapsulation | private fields with getters in every class; rules live inside the class (`Project.post()` refuses non-members) |
| Interface | `JsonSerializable`, implemented by `Person`, `Post`, `ChatMessage` |
| Enum | `PostType` |
| Custom exception | `CampusException` carries an HTTP status |
| Collections | `ArrayList`, `LinkedHashSet`, `HashMap`, `LinkedHashMap` (also used as a small LRU cache in `SessionManager`) |
| Composition | `CampusStore` owns people, posts and messages; `ProjectApi` owns `Accounts` and `Project`s |

## 4. How it is built
`Main` starts the server. `StaticHandler` serves the page. `ApiHandler` receives `/api/...` requests and passes them to `ProjectApi`
(shared accounts and project chat) or to a per-visitor `CampusStore` (Discover, People, Inbox, Activity).
The code is split into packages `util`, `model`, `service` and `web`, so the web layer depends on the rules and never the other way round. A class diagram is in `UML.md`.

## 5. Security
- Passwords are hashed with PBKDF2 and a random salt; they are never stored as plain text.
- Eight wrong logins lock an account for ten minutes.
- Cookies are `HttpOnly` and `SameSite=Strict`.
- The server checks the `Host` and `Origin` headers and only accepts JSON for changes.
- The members-only chat rule is checked on the server, so the browser cannot skip it.
- All text shown on the page is escaped, and sizes are limited (request size, JSON depth, message length).
- Rate limits: per IP address for all requests, for changes and for sign-ins; per user for chat messages (`RateLimiter`).
- Cookies are also marked `Secure` on HTTPS, and the server sends CSP, `X-Frame-Options`, `nosniff` and HSTS headers.
- Visitor ids are issued only by the server, so a made-up cookie value is ignored.

## 6. Testing
`java -cp out com.campusconnect.Tests` runs 54 checks (JSON limits, rate limiter, Origin check, accounts, login lock, members-only chat through the API, save and load from disk, classes). The running server was also tested with curl (cookie flags, blocked Origin and Host, size limits, rate limits).

## 7. Limits and future work
- Passwords can't be reset, and there is no email check.
- Data is one JSON file. Free hosting without a persistent disk forgets it when the app restarts; a database would fix this.
- Not built yet: free-time matching, meetup-spot voting, Bangla language switch, notifications.


## Post-based team chat integration

CampusConnect now treats a Project, Research call, Study Group, Club, and Opportunity as a shared campus post. A post is created from the Discover page and is stored by the Java backend. The owner is automatically a member. A visitor must join that particular post before the chat composer and message history are made available. The backend checks membership again for every message request, so hiding the chat in the browser is not the only security control. Leaving a post removes chat access, and deleting a post is restricted to its owner.

The frontend presents the chat inline inside the matching post card rather than in a separate Project Chat navigation page. Animated transitions and responsive card/button feedback are used for navigation and interaction.

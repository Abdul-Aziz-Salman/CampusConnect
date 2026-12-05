package com.campusconnect;

import com.campusconnect.model.Person;
import com.campusconnect.model.PostType;
import com.campusconnect.model.Student;
import com.campusconnect.model.Teacher;
import com.campusconnect.service.Accounts;
import com.campusconnect.service.Project;
import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;
import com.campusconnect.web.Http;
import com.campusconnect.web.ProjectApi;
import com.campusconnect.web.RateLimiter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

/** Simple self-checking tests (no libraries needed). Run with:  java Tests */
public class Tests {
    private static int failed = 0;
    private static int total = 0;

    private static void check(String name, boolean ok) {
        total++;
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
        if (!ok) {
            failed++;
        }
    }

    interface Action {
        void run() throws Exception;
    }

    private static boolean fails(Action a, int status) {
        try {
            a.run();
        } catch (CampusException e) {
            return e.getStatus() == status;
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    private static Map<String, Object> obj(String json) throws CampusException {
        return Json.parseObject(json);
    }

    private static ProjectApi.Result post(ProjectApi api, String path, String json, String token) throws CampusException {
        return api.route("POST", path, obj(json), token);
    }

    public static void main(String[] args) throws Exception {
        // Json
        String text = "he said \"hi\"\nnew line \\ slash";
        check("Json quote/parse round trip", Json.parseObject("{\"a\":" + Json.quote(text) + "}").get("a").equals(text));
        check("Json rejects broken input", fails(() -> Json.parseObject("{bad"), 400));
        check("Json reads string lists", Json.getStrings(Json.parseObject("{\"x\":[\"a\",\" \",\"b\"]}"), "x", 10, 10).size() == 2);
        String deep = "{\"a\":" + "[".repeat(5000) + "]".repeat(5000) + "}";
        check("Json refuses very deep nesting (no crash)", fails(() -> Json.parseObject(deep), 400));
        check("Json reads big numbers as long", Json.getLong(Json.parseObject("{\"t\":1767000000000}"), "t", 0) == 1767000000000L);

        // Rate limiter
        RateLimiter limiter = new RateLimiter(3, 1000);
        check("rate limiter allows up to the limit", limiter.allow("ip", 0) && limiter.allow("ip", 1) && limiter.allow("ip", 2));
        check("rate limiter blocks the next one", !limiter.allow("ip", 3));
        check("rate limiter keeps keys apart", limiter.allow("other", 3));
        check("rate limiter allows again after the window", limiter.allow("ip", 1500));

        // Origin check
        check("same-site Origin accepted", Http.originMatches("https://campus.example.com", "campus.example.com"));
        check("local Origin accepted", Http.originMatches("http://localhost:8080", "localhost:8080"));
        check("other-site Origin rejected", !Http.originMatches("https://evil.com", "campus.example.com"));
        check("odd Origin values rejected", !Http.originMatches("null", "x.com") && !Http.originMatches("ftp://x.com", "x.com"));

        // Accounts
        Accounts accounts = new Accounts();
        String token = accounts.register("Rafi_1", "secret1", "Rafi");
        check("register gives a working login token", "rafi_1".equals(accounts.usernameFor(token)));
        check("username is case-insensitive", accounts.login("RAFI_1", "secret1") != null);
        check("duplicate username rejected", fails(() -> accounts.register("rafi_1", "secret1", "x"), 400));
        check("short password rejected", fails(() -> accounts.register("sadia", "123", "x"), 400));
        check("bad username rejected", fails(() -> accounts.register("a b", "secret1", "x"), 400));
        check("wrong password rejected", fails(() -> accounts.login("rafi_1", "wrong!!"), 400));
        check("unknown user gets the same error", fails(() -> accounts.login("nobody", "secret1"), 400));
        accounts.logout(token);
        check("logout invalidates the token", accounts.usernameFor(token) == null);
        check("made-up token is not a user", accounts.usernameFor("abc") == null && accounts.usernameFor(null) == null);
        for (int i = 0; i < 8; i++) {
            fails(() -> accounts.login("rafi_1", "wrong!!"), 400);
        }
        check("8 wrong tries lock the account for a while", fails(() -> accounts.login("rafi_1", "secret1"), 429));
        check("saved accounts never contain the password", !accounts.toStorageJson().contains("secret1"));

        // Project chat rule
        Project p = new Project("owner", "Team", "desc");
        check("owner is a member", p.isMember("owner"));
        check("non-member cannot chat (403)", fails(() -> p.post("guest", "hi"), 403));
        p.join("guest");
        p.post("guest", "hello team");
        check("member can chat", p.toJson("guest", accounts).contains("hello team"));
        check("non-members never receive messages", !p.toJson("stranger", accounts).contains("hello team"));
        check("empty message rejected", fails(() -> p.post("guest", "   "), 400));
        check("joining twice rejected", fails(() -> p.join("guest"), 400));
        check("owner cannot leave", fails(() -> p.leave("owner"), 400));
        p.leave("guest");
        check("left member is locked out again", fails(() -> p.post("guest", "x"), 403));
        Project copy = Project.fromMap(Json.parseObject(p.toStorageJson()));
        check("project survives save and load", copy.getId() == p.getId() && copy.isMember("owner"));
        check("saved messages come back", copy.toJson("owner", accounts).contains("hello team"));

        // The API layer (what the website calls), without any network
        ProjectApi api = new ProjectApi(null);
        ProjectApi.Result amy = post(api, "/api/auth/register", "{\"username\":\"amy\",\"password\":\"secret1\",\"name\":\"Amy\"}", null);
        ProjectApi.Result bob = post(api, "/api/auth/register", "{\"username\":\"bob\",\"password\":\"secret2\",\"name\":\"Bob\"}", null);
        check("sign up returns a cookie token and the user", amy.newToken != null && amy.json.contains("\"name\":\"Amy\""));
        post(api, "/api/connections/toggle", "{\"username\":\"bob\",\"connect\":true}", amy.newToken);
        check("connections are mutual between accounts", api.route("GET", "/api/projects", obj("{}"), amy.newToken).json.contains("\"connections\":[\"bob\"]") && api.route("GET", "/api/projects", obj("{}"), bob.newToken).json.contains("\"connections\":[\"amy\"]"));
        post(api, "/api/connections/toggle", "{\"username\":\"bob\",\"connect\":false}", amy.newToken);
        check("accounts can remove a connection", api.route("GET", "/api/projects", obj("{}"), amy.newToken).json.contains("\"connections\":[]"));
        post(api, "/api/messenger/public/send", "{\"body\":\"Hello campus\"}", amy.newToken);
        check("public chat unread count is per account", api.route("GET", "/api/messenger", obj("{}"), bob.newToken).json.contains("\"publicUnread\":1"));
        post(api, "/api/messenger/read", "{\"thread\":\"public\"}", bob.newToken);
        check("reading public chat clears unread count", api.route("GET", "/api/messenger", obj("{}"), bob.newToken).json.contains("\"publicUnread\":0"));
        post(api, "/api/messenger/direct/send", "{\"to\":\"bob\",\"body\":\"Hi Bob\"}", amy.newToken);
        check("direct message creates private unread thread", api.route("GET", "/api/messenger", obj("{}"), bob.newToken).json.contains("\"unread\":1"));
        post(api, "/api/messenger/read", "{\"thread\":\"dm:amy\"}", bob.newToken);
        check("reading a DM clears its unread count", api.route("GET", "/api/messenger", obj("{}"), bob.newToken).json.contains("\"unread\":0"));
        check("logged-out visitors see no projects", api.route("GET", "/api/projects", obj("{}"), null).json.equals("{\"me\":null,\"projects\":[]}"));
        check("creating a project needs a login (401)", fails(() -> post(api, "/api/projects", "{\"title\":\"X\"}", null), 401));
        check("a project needs a title", fails(() -> post(api, "/api/projects", "{\"title\":\" \"}", amy.newToken), 400));
        check("project requires at least one skill", fails(() -> post(api, "/api/projects", "{\"title\":\"Missing skills\"}", amy.newToken), 400));
        ProjectApi.Result created = post(api, "/api/projects", "{\"title\":\"OOP team\",\"description\":\"final project\",\"deadline\":\"2027-01-20\",\"skillsNeeded\":[\"Java\"]}", amy.newToken);
        check("owner sees the new project and deadline", created.json.contains("OOP team") && created.json.contains("\"isOwner\":true") && created.json.contains("2027-01-20"));
        int id = (int) Double.parseDouble(created.json.replaceAll(".*\"projects\":\\[\\{\"id\":(\\d+).*", "$1"));
        post(api, "/api/projects/save", "{\"id\":" + id + ",\"saved\":true}", amy.newToken);
        check("users can save a post", api.route("GET", "/api/projects", obj("{}"), amy.newToken).json.contains("\"savedPostIds\":[" + id + "]"));
        post(api, "/api/projects/save", "{\"id\":" + id + ",\"saved\":false}", amy.newToken);
        post(api, "/api/projects/report", "{\"id\":" + id + ",\"reason\":\"spam\"}", bob.newToken);
        check("duplicate post reports are blocked", fails(() -> post(api, "/api/projects/report", "{\"id\":" + id + ",\"reason\":\"spam\"}", bob.newToken), 400));
        post(api, "/api/projects/send", "{\"id\":" + id + ",\"body\":\"secret plan\"}", amy.newToken);
        String bobView = api.route("GET", "/api/projects", obj("{}"), bob.newToken).json;
        check("outsider sees the project but not its chat", bobView.contains("OOP team") && !bobView.contains("secret plan"));
        check("outsider cannot write (403)", fails(() -> post(api, "/api/projects/send", "{\"id\":" + id + ",\"body\":\"hi\"}", bob.newToken), 403));
        check("outsider cannot delete (403)", fails(() -> post(api, "/api/projects/delete", "{\"id\":" + id + "}", bob.newToken), 403));
        post(api, "/api/projects/join", "{\"id\":" + id + "}", bob.newToken);
        check("join request does not grant access before approval", api.route("GET", "/api/projects", obj("{}"), bob.newToken).json.contains("\"isPending\":true") && !api.route("GET", "/api/projects", obj("{}"), bob.newToken).json.contains("secret plan"));
        check("only the owner can approve a join request", fails(() -> post(api, "/api/projects/approve", "{\"id\":" + id + ",\"username\":\"bob\"}", bob.newToken), 403));
        post(api, "/api/projects/approve", "{\"id\":" + id + ",\"username\":\"bob\"}", amy.newToken);
        Thread.sleep(3);
        post(api, "/api/projects/send", "{\"id\":" + id + ",\"body\":\"New team update\"}", amy.newToken);
        check("joined group reports unread messages", api.route("GET", "/api/messenger", obj("{}"), bob.newToken).json.contains("\"id\":" + id + ",\"count\":1"));
        post(api, "/api/messenger/read", "{\"thread\":\"group:" + id + "\"}", bob.newToken);
        check("reading group chat clears unread count", api.route("GET", "/api/messenger", obj("{}"), bob.newToken).json.contains("\"id\":" + id + ",\"count\":0"));
        check("after joining, the chat is visible", api.route("GET", "/api/projects", obj("{}"), bob.newToken).json.contains("secret plan"));
        check("unknown project is 404", fails(() -> post(api, "/api/projects/join", "{\"id\":99999}", bob.newToken), 404));
        int tooFast = 0;
        for (int i = 0; i < 25; i++) {
            try {
                post(api, "/api/projects/send", "{\"id\":" + id + ",\"body\":\"spam\"}", bob.newToken);
            } catch (CampusException e) {
                if (e.getStatus() == 429) {
                    tooFast++;
                }
            }
        }
        check("chat spam is slowed down (429)", tooFast > 0);
        ProjectApi.Result out = post(api, "/api/auth/logout", "{}", amy.newToken);
        check("logout clears the cookie and the token stops working", out.clearToken && fails(() -> post(api, "/api/projects", "{\"title\":\"Y\"}", amy.newToken), 401));
        ProjectApi.Result back = post(api, "/api/auth/login", "{\"username\":\"AMY\",\"password\":\"secret1\"}", null);
        post(api, "/api/projects/delete", "{\"id\":" + id + "}", back.newToken);
        check("owner can delete the project", !api.route("GET", "/api/projects", obj("{}"), back.newToken).json.contains("OOP team"));
        check("wrong current password cannot change password", fails(() -> post(api, "/api/auth/change-password", "{\"oldPassword\":\"wrong!!\",\"newPassword\":\"newpass9\"}", back.newToken), 400));
        post(api, "/api/auth/change-password", "{\"oldPassword\":\"secret1\",\"newPassword\":\"newpass9\"}", back.newToken);
        check("new password works after change", post(api, "/api/auth/login", "{\"username\":\"amy\",\"password\":\"newpass9\"}", null).newToken != null);

        // Saving to disk and loading again
        Path file = Files.createTempFile("campusconnect-test", ".json");
        Files.delete(file);
        ProjectApi first = new ProjectApi(file);
        ProjectApi.Result zed = post(first, "/api/auth/register", "{\"username\":\"zed\",\"password\":\"secret3\",\"name\":\"Zed\"}", null);
        post(first, "/api/profile", "{\"name\":\"Zed Student\",\"university\":\"DIU\",\"department\":\"CSE\",\"skills\":[\"Java\",\"Git & GitHub\"],\"github\":\"https://github.com/zed\"}", zed.newToken);
        post(first, "/api/projects", "{\"title\":\"Saved project\",\"deadline\":\"2027-02-01\",\"skillsNeeded\":[\"Python\"]}", zed.newToken);
        first.saveNow();
        String onDisk = new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
        check("data file has no plain password", !onDisk.contains("secret3"));
        ProjectApi second = new ProjectApi(file);
        ProjectApi.Result again = post(second, "/api/auth/login", "{\"username\":\"zed\",\"password\":\"secret3\"}", null);
        check("account, profile and project survive a restart", again.newToken != null && again.json.contains("Saved project") && again.json.contains("2027-02-01") && again.json.contains("Zed Student") && again.json.contains("Git & GitHub"));
        Files.delete(file);

        // Classes and polymorphism
        Person s = new Student(1, "A", "", "CSE", "3rd", "", Arrays.asList("Java"), Arrays.asList("AI"), Arrays.asList());
        Person t = new Teacher(2, "B", "", "CSE", "Lecturer", "", Arrays.asList("AI"), Arrays.asList("Java"), Arrays.asList());
        check("Student and Teacher report their own role", s.getRole().equals("student") && t.getRole().equals("teacher"));
        check("only students have a year", s.getYear().equals("3rd") && t.getYear().isEmpty());
        check("Teacher JSON uses researchAreas", t.toJson().contains("researchAreas") && !s.toJson().contains("researchAreas"));
        check("unknown post type rejected", fails(() -> PostType.fromKey("nope"), 400));
        check("returned lists cannot be changed from outside", fails(() -> {
            try {
                s.getSkills().add("hack");
            } catch (UnsupportedOperationException e) {
                throw new CampusException(400, "read only");
            }
        }, 400));

        System.out.println(failed == 0 ? "\nAll " + total + " tests passed." : "\n" + failed + " of " + total + " test(s) FAILED.");
        System.exit(failed == 0 ? 0 : 1);
    }
}

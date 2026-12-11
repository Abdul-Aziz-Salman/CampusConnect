package com.campusconnect.web;

import com.campusconnect.service.Accounts;
import com.campusconnect.service.CallManager;
import com.campusconnect.service.Project;
import com.campusconnect.service.SupabasePersistence;
import com.campusconnect.service.SupabaseStorage;
import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.net.HttpURLConnection;
import java.net.URL;

/** Shared accounts and project chat. Everything is saved to one JSON file. */
public final class ProjectApi {
    private static final int MAX_PROJECTS = 1000;
    private static final int MAX_PROJECTS_PER_USER = 10;

    /** What a request produced: the JSON to send, plus a login cookie to set or clear. */
    public static class Result {
        public final String json;
        public final String newToken;
        public final boolean clearToken;

        private Result(String json, String newToken, boolean clearToken) {
            this.json = json;
            this.newToken = newToken;
            this.clearToken = clearToken;
        }
    }

    private final Accounts accounts = new Accounts();
    private final CallManager callManager = new CallManager();
    private final List<Project> projects = new ArrayList<>(); // newest first
    private final Map<String, Profile> profiles = new HashMap<>();
    private final Map<String, Set<Integer>> savedPosts = new HashMap<>();
    private final Map<String, String> reports = new HashMap<>();
    private final Map<String, Long> readTimes = new HashMap<>();
    private final Map<String, Set<String>> connections = new HashMap<>();
    // Sender username -> usernames who have received a pending connection request.
    private final Map<String, Set<String>> connectionRequests = new HashMap<>();
    private final Map<String, Long> lastSeen = new HashMap<>();
    private final Map<String, FileAttachment> attachments = new HashMap<>();
    private final SupabaseStorage fileStore = new SupabaseStorage();
    private static final class FileAttachment {
        String id, owner, targetType, target, path, name, mime; long size; boolean attached;
        String toJson() { return "{\"id\":"+Json.quote(id)+",\"owner\":"+Json.quote(owner)+",\"targetType\":"+Json.quote(targetType)+",\"target\":"+Json.quote(target)+",\"path\":"+Json.quote(path)+",\"name\":"+Json.quote(name)+",\"mime\":"+Json.quote(mime)+",\"size\":"+size+",\"attached\":"+attached+"}"; }
    }
    private static final class Profile {
        String name="", handle="", role="student", designation="", university="", department="", year="", bio="", github="", linkedin="", portfolio="", facebook="", whatsapp="", instagram="", x="", phone="", avatar="";
        List<String> researchAreas=new ArrayList<>(), expertise=new ArrayList<>();
        List<String> skills=new ArrayList<>(), interests=new ArrayList<>(), lookingFor=new ArrayList<>();
        String toJson() {
            return "{\"name\":"+Json.quote(name)+",\"handle\":"+Json.quote(handle)+",\"role\":"+Json.quote(role)+",\"designation\":"+Json.quote(designation)+",\"researchAreas\":"+Json.strings(researchAreas)+",\"expertise\":"+Json.strings(expertise)+",\"university\":"+Json.quote(university)+",\"department\":"+Json.quote(department)+",\"year\":"+Json.quote(year)+",\"bio\":"+Json.quote(bio)+",\"github\":"+Json.quote(github)+",\"linkedin\":"+Json.quote(linkedin)+",\"portfolio\":"+Json.quote(portfolio)+",\"facebook\":"+Json.quote(facebook)+",\"whatsapp\":"+Json.quote(whatsapp)+",\"instagram\":"+Json.quote(instagram)+",\"x\":"+Json.quote(x)+",\"phone\":"+Json.quote(phone)+",\"avatar\":"+Json.quote(avatar)+",\"skills\":"+Json.strings(skills)+",\"interests\":"+Json.strings(interests)+",\"lookingFor\":"+Json.strings(lookingFor)+"}";
        }
        String toPublicJson() {
            return "{\"name\":"+Json.quote(name)+",\"handle\":"+Json.quote(handle)+",\"role\":"+Json.quote(role)+",\"designation\":"+Json.quote(designation)+",\"researchAreas\":"+Json.strings(researchAreas)+",\"expertise\":"+Json.strings(expertise)+",\"avatar\":"+Json.quote(avatar)+",\"university\":"+Json.quote(university)+",\"department\":"+Json.quote(department)+",\"year\":"+Json.quote(year)+",\"bio\":"+Json.quote(bio)+",\"github\":"+Json.quote(github)+",\"linkedin\":"+Json.quote(linkedin)+",\"portfolio\":"+Json.quote(portfolio)+",\"facebook\":"+Json.quote(facebook)+",\"whatsapp\":"+Json.quote(whatsapp)+",\"instagram\":"+Json.quote(instagram)+",\"x\":"+Json.quote(x)+",\"phone\":"+Json.quote(phone)+",\"skills\":"+Json.strings(skills)+",\"interests\":"+Json.strings(interests)+",\"lookingFor\":"+Json.strings(lookingFor)+"}";
        }
    }

    private static final int MAX_SHARED_MESSAGES = 500;
    private static final class ChatEntry {
        final String from, to, body; final long time;
        ChatEntry(String from, String to, String body, long time) { this.from=from; this.to=to; this.body=body; this.time=time; }
    }
    private final List<ChatEntry> publicMessages = new ArrayList<>();
    private final List<ChatEntry> directMessages = new ArrayList<>();
    private final RateLimiter chatLimit = new RateLimiter(20, 30_000); // per user
    private final Path dataFile;
    private final SupabasePersistence remoteStore = new SupabasePersistence();
    private volatile boolean dirty = false;

    /** dataFile may be null (nothing is saved), which is what the tests use. */
    public ProjectApi(Path dataFile) {
        this.dataFile = dataFile;
        accounts.setOnChange(this::markDirty);
        if (dataFile != null || remoteStore.isConfigured()) {
            load();
            Thread saver = new Thread(() -> {
                while (true) {
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (dirty) {
                        saveNow();
                    }
                }
            }, "cc-saver");
            saver.setDaemon(true);
            saver.start();
        }
    }

    public static boolean handles(String path) {
        return path.startsWith("/api/auth/") || path.equals("/api/projects") || path.startsWith("/api/projects/") || path.equals("/api/messenger") || path.startsWith("/api/messenger/") || path.equals("/api/profile") || path.equals("/api/calls") || path.startsWith("/api/calls/") || path.equals("/api/presence") || path.equals("/api/connections") || path.startsWith("/api/connections/") || path.startsWith("/api/files/") || path.startsWith("/api/admin/");
    }

    /** True only when the supplied session token belongs to a logged-in account. */
    public boolean isAuthenticated(String token) {
        return accounts.usernameFor(token) != null;
    }

    private void markDirty() {
        dirty = true;
    }

    private static String rawString(Map<String, Object> data, String key) {
        Object value = data.get(key);
        return value instanceof String ? (String) value : "";
    }

    public Result route(String method, String path, Map<String, Object> data, String token) throws CampusException {
        // Password hashing is slow, so these calls run without holding this object's lock.
        if (method.equals("POST") && path.equals("/api/auth/register")) {
            String role = rawString(data, "role");
            if (role.isEmpty()) role = "student"; // Backward compatibility for older API clients.
            if (!role.equals("student") && !role.equals("teacher")) throw new CampusException("Choose Student or Teacher first.");
            String t = accounts.register(Json.getString(data, "username"), rawString(data, "password"),
                    Json.getString(data, "name"), role);
            return new Result(stateJson(accounts.usernameFor(t)), t, false);
        }
        if (method.equals("POST") && path.equals("/api/auth/login")) {
            String t = accounts.login(Json.getString(data, "username"), rawString(data, "password"));
            String signedInUser = accounts.usernameFor(t);
            String selectedRole = rawString(data, "role");
            if (!selectedRole.isEmpty() && !accounts.roleFor(signedInUser).equals(selectedRole)) {
                accounts.logout(t);
                throw new CampusException("This account is registered as a " + accounts.roleFor(signedInUser) + ". Choose that role to log in.");
            }
            return new Result(stateJson(signedInUser), t, false);
        }
        if (method.equals("POST") && path.equals("/api/auth/logout")) {
            accounts.logout(token);
            return new Result(stateJson(null), null, true);
        }
        String me = accounts.usernameFor(token);
        if (me != null) lastSeen.put(me, System.currentTimeMillis());
        if (path.equals("/api/presence")) {
            if (me == null) throw new CampusException(401, "Log in first.");
            lastSeen.put(me, System.currentTimeMillis());
            return new Result(stateJson(me), null, false);
        }
        if (method.equals("POST") && path.equals("/api/auth/change-username")) {
            if (me == null) throw new CampusException(401, "Log in first.");
            String next = rawString(data, "newUsername").trim().toLowerCase(java.util.Locale.ROOT);
            accounts.changeUsername(me, rawString(data, "currentPassword"), next);
            renameAccountReferences(me, next);
            markDirty();
            return new Result(stateJson(next), null, false);
        }
        if (method.equals("POST") && path.equals("/api/auth/change-password")) {
            if (me == null) throw new CampusException(401, "Log in first.");
            accounts.changePassword(me, token, rawString(data,"oldPassword"), rawString(data,"newPassword"));
            return new Result(stateJson(me), null, false);
        }
        if (path.startsWith("/api/admin/")) return routeAdmin(method,path,data,me);
        if (path.startsWith("/api/files/")) return routeFiles(method,path,data,me);
        if (path.equals("/api/profile")) return routeProfile(method, data, me);
        if (path.equals("/api/calls/ice-servers")) {
            if (!"GET".equals(method)) throw new CampusException(405, "Method not allowed.");
            if (me == null) throw new CampusException(401, "Log in first.");
            return new Result(turnIceServers(), null, false);
        }
        if (path.equals("/api/calls") || path.startsWith("/api/calls/")) return new Result(callManager.route(method, path, data, me, accounts, connections), null, false);
        if (path.equals("/api/connections") || path.startsWith("/api/connections/")) return routeConnections(method,path,data,me);
        if (path.equals("/api/messenger") || path.startsWith("/api/messenger/")) return routeMessenger(method, path, data, me);
        return routeProjects(method, path, data, me);
    }



    /** Retrieves Metered TURN ICE servers without exposing the credential API key to browsers. */
    private String turnIceServers() throws CampusException {
        // Optional static ICE server configuration avoids a runtime HTTPS dependency on
        // the Metered app hostname. Store the complete Metered ICE server array in Render.
        String configuredIceServers = System.getenv("METERED_ICE_SERVERS_JSON");
        if (configuredIceServers != null && !configuredIceServers.trim().isEmpty()) {
            String iceJson = configuredIceServers.trim();
            if (!iceJson.startsWith("[") || !iceJson.endsWith("]")) {
                throw new CampusException(500, "Metered ICE server configuration is invalid. Check METERED_ICE_SERVERS_JSON.");
            }
            return "{\"turnAvailable\":true,\"iceServers\":" + iceJson + "}";
        }

        String appDomain = System.getenv("METERED_APP_DOMAIN");
        String apiKey = System.getenv("METERED_TURN_API_KEY");
        if (appDomain == null || appDomain.trim().isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
            return "{\"turnAvailable\":false,\"iceServers\":[{\"urls\":[\"stun:stun.l.google.com:19302\"]}]}";
        }
        String domain = appDomain.trim().replaceFirst("^https?://", "").replaceAll("/+$", "");
        if (!domain.matches("[A-Za-z0-9_.-]+\\.metered\\.live")) {
            throw new CampusException(500, "Metered TURN app domain configuration is invalid.");
        }
        HttpURLConnection connection = null;
        try {
            String encodedKey = java.net.URLEncoder.encode(apiKey.trim(), "UTF-8");
            URL url = new URL("https://" + domain + "/api/v1/turn/credentials?apiKey=" + encodedKey);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            int status = connection.getResponseCode();
            java.io.InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder body = new StringBuilder();
            if (stream != null) {
                try (java.io.InputStream in = stream) {
                    byte[] buffer = new byte[4096]; int n;
                    while ((n = in.read(buffer)) != -1) body.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
                }
            }
            String iceServers = body.toString().trim();
            if (status < 200 || status >= 300 || !iceServers.startsWith("[") || !iceServers.endsWith("]")) {
                System.err.println("Metered TURN credential request failed (HTTP " + status + ").");
                throw new CampusException(502, "Metered TURN credentials could not be obtained. Check the app domain and TURN credential API key.");
            }
            return "{\"turnAvailable\":true,\"iceServers\":" + iceServers + "}";
        } catch (CampusException e) {
            throw e;
        } catch (Exception e) {
            System.err.println("Metered TURN request failed: " + e.getClass().getSimpleName());
            throw new CampusException(502, "TURN relay service is temporarily unavailable. Please try again.");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private synchronized Result routeConnections(String method, String path, Map<String,Object> data, String me) throws CampusException {
        if (me == null) throw new CampusException(401, "Log in first.");
        if (method.equals("GET")) return new Result(stateJson(me), null, false);
        if (!method.equals("POST")) throw new CampusException(404, "Not found.");

        String other = Json.getString(data, "username").toLowerCase(java.util.Locale.ROOT);
        if (other.isEmpty() || other.equals(me) || !accounts.exists(other))
            throw new CampusException("Choose a valid student account.");

        Set<String> mine = connections.computeIfAbsent(me, k -> new HashSet<>());
        Set<String> theirs = connections.computeIfAbsent(other, k -> new HashSet<>());
        Set<String> outgoing = connectionRequests.computeIfAbsent(me, k -> new HashSet<>());
        Set<String> incomingFromOther = connectionRequests.computeIfAbsent(other, k -> new HashSet<>());

        if (path.equals("/api/connections/toggle")) {
            // Legacy toggle endpoint is an immediate mutual connection action.
            if (Boolean.TRUE.equals(data.get("connect"))) {
                mine.add(other);
                theirs.add(me);
                outgoing.remove(other);
                incomingFromOther.remove(me);
            } else {
                mine.remove(other);
                theirs.remove(me);
                outgoing.remove(other);
                incomingFromOther.remove(me);
            }
        } else if (path.equals("/api/connections/request")) {
            if (mine.contains(other)) throw new CampusException("You are already connected.");
            if (outgoing.contains(other)) throw new CampusException("Connection request already sent.");
            outgoing.add(other);
        } else if (path.equals("/api/connections/accept")) {
            if (!incomingFromOther.remove(me)) throw new CampusException("There is no pending request from this student.");
            mine.add(other);
            theirs.add(me);
            outgoing.remove(other);
        } else if (path.equals("/api/connections/cancel") || (path.equals("/api/connections/toggle") && Boolean.FALSE.equals(data.get("connect")))) {
            outgoing.remove(other);
        } else if (path.equals("/api/connections/decline")) {
            incomingFromOther.remove(me);
        } else if (path.equals("/api/connections/remove")) {
            mine.remove(other);
            theirs.remove(me);
        } else {
            throw new CampusException(404, "Unknown connection action.");
        }

        markDirty();
        return new Result(stateJson(me), null, false);
    }

    private synchronized void renameAccountReferences(String oldName, String newName) {
        if(oldName.equals(newName)) return;
        if(profiles.containsKey(oldName)) profiles.put(newName,profiles.remove(oldName));
        if(savedPosts.containsKey(oldName)) savedPosts.put(newName,savedPosts.remove(oldName));
        if(connections.containsKey(oldName)) connections.put(newName,connections.remove(oldName));
        if(connectionRequests.containsKey(oldName)) connectionRequests.put(newName,connectionRequests.remove(oldName));
        for(Set<String> values:connections.values()) if(values.remove(oldName)) values.add(newName);
        for(Set<String> values:connectionRequests.values()) if(values.remove(oldName)) values.add(newName);
        if(lastSeen.containsKey(oldName)) lastSeen.put(newName,lastSeen.remove(oldName));
        Map<String,Long> moved=new HashMap<>();
        for(Map.Entry<String,Long> e:readTimes.entrySet()) {
            String key=e.getKey();
            String next=key.replace(oldName+":",newName+":").replace(":dm:"+oldName,":dm:"+newName);
            if(!next.equals(key)) moved.put(next,e.getValue());
        }
        readTimes.keySet().removeIf(k -> k.startsWith(oldName+":") || k.contains(":dm:"+oldName));
        readTimes.putAll(moved);
        for(int i=0;i<publicMessages.size();i++) {
            ChatEntry e=publicMessages.get(i);
            if(e.from.equals(oldName)) publicMessages.set(i,new ChatEntry(newName,e.to,e.body,e.time));
        }
        for(int i=0;i<directMessages.size();i++) {
            ChatEntry e=directMessages.get(i);
            directMessages.set(i,new ChatEntry(e.from.equals(oldName)?newName:e.from,
                    e.to.equals(oldName)?newName:e.to,e.body,e.time));
        }
        for(Project project:projects) project.renameUser(oldName,newName);
    }

    private synchronized Result routeProfile(String method, Map<String,Object> data, String me) throws CampusException {
        if (me == null) throw new CampusException(401, "Log in first.");
        if (method.equals("GET")) return new Result(stateJson(me), null, false);
        if (!method.equals("POST")) throw new CampusException(404, "Not found.");
        Profile p = new Profile();
        p.role = accounts.roleFor(me);
        p.name = clean(Json.getString(data,"name"),80);
        if (p.name.isEmpty()) throw new CampusException("Add your name first.");
        p.handle = clean(Json.getString(data,"handle"),30);
        if (!p.handle.isEmpty() && !p.handle.matches("[A-Za-z0-9._]{3,30}")) throw new CampusException("Username must be 3-30 characters and use only letters, numbers, dots or underscores.");
        p.university = clean(Json.getString(data,"university"),100);
        p.department = clean(Json.getString(data,"department"),80);
        p.year = p.role.equals("student") ? clean(Json.getString(data,"year"),40) : "";
        p.designation = p.role.equals("teacher") ? clean(Json.getString(data,"designation"),80) : "";
        p.researchAreas = p.role.equals("teacher") ? Json.getStrings(data,"researchAreas",20,50) : new ArrayList<>();
        p.expertise = p.role.equals("teacher") ? Json.getStrings(data,"expertise",20,50) : new ArrayList<>();
        p.bio = clean(Json.getString(data,"bio"),500);
        p.github = safeUrl(Json.getString(data,"github"),"github");
        p.linkedin = safeUrl(Json.getString(data,"linkedin"),"linkedin");
        p.portfolio = safeUrl(Json.getString(data,"portfolio"),"portfolio");
        p.facebook = safeUrl(Json.getString(data,"facebook"),"facebook");
        p.whatsapp = safeUrl(Json.getString(data,"whatsapp"),"whatsapp");
        p.instagram = safeUrl(Json.getString(data,"instagram"),"instagram");
        p.x = safeUrl(Json.getString(data,"x"),"x");
        p.phone = clean(Json.getString(data,"phone"),30).replaceAll("[^0-9+() -]", "");
        p.skills = p.role.equals("teacher") ? p.expertise : Json.getStrings(data,"skills",20,50);
        p.interests = p.role.equals("teacher") ? p.researchAreas : Json.getStrings(data,"interests",20,50);
        p.lookingFor = Json.getStrings(data,"lookingFor",10,60);
        String avatar = Json.getString(data,"avatar");
        if (!avatar.isEmpty()) {
            if (!(avatar.startsWith("data:image/png;base64,") || avatar.startsWith("data:image/jpeg;base64,") || avatar.startsWith("data:image/webp;base64,")) || avatar.length() > 700000)
                throw new CampusException("Profile photo must be PNG, JPG or WEBP and smaller than 500 KB.");
            p.avatar = avatar;
        } else if (profiles.containsKey(me)) p.avatar = profiles.get(me).avatar;
        profiles.put(me,p);
        markDirty();
        return new Result(stateJson(me), null, false);
    }
    private static String clean(String value,int max) {
        String v=value==null?"":value.trim();
        return v.length()>max?v.substring(0,max):v;
    }
    private static String safeUrl(String value, String service) {
        String v=clean(value,200);
        if (v.isEmpty()) return "";
        // Accept common pasted handles and domains, but never permit javascript:, data: or other schemes.
        if (v.startsWith("@")) v=v.substring(1);
        if (!v.matches("(?i)^https?://.*")) {
            if (v.matches("(?i)^www\\..+") || v.matches("(?i)^[a-z0-9.-]+\\.[a-z]{2,}(/.*)?$")) {
                v="https://"+v;
            } else if (service.equals("whatsapp") && v.replaceAll("[^0-9]","").length() >= 8) {
                v="https://wa.me/"+v.replaceAll("[^0-9]","");
            } else if (v.matches("[A-Za-z0-9._-]{1,80}")) {
                String host;
                switch(service) {
                    case "github": host="https://github.com/"; break;
                    case "linkedin": host="https://www.linkedin.com/in/"; break;
                    case "facebook": host="https://www.facebook.com/"; break;
                    case "instagram": host="https://www.instagram.com/"; break;
                    case "x": host="https://x.com/"; break;
                    default: return "";
                }
                v=host+v;
            } else return "";
        }
        try {
            java.net.URI uri=new java.net.URI(v);
            String scheme=uri.getScheme();
            if (uri.getHost()==null || scheme==null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))) return "";
            return uri.toASCIIString();
        } catch (java.net.URISyntaxException ex) {
            return "";
        }
    }

    private synchronized Result routeMessenger(String method, String path, Map<String, Object> data, String me)
            throws CampusException {
        if (me == null) throw new CampusException(401, "Log in first.");
        if (method.equals("GET") && path.equals("/api/messenger")) return new Result(messengerJson(me), null, false);
        if (method.equals("POST") && path.equals("/api/messenger/read")) {
            String thread=Json.getString(data,"thread");
            if (thread.equals("public")) {
                // Public room is available to every signed-in account.
            } else if (thread.startsWith("dm:")) {
                String contact=thread.substring(3);
                if (contact.isEmpty() || contact.equals(me) || !accounts.exists(contact))
                    throw new CampusException("That direct conversation does not exist.");
            } else if (thread.startsWith("group:")) {
                int id;
                try { id=Integer.parseInt(thread.substring(6)); }
                catch(NumberFormatException e) { throw new CampusException("That group conversation does not exist."); }
                Project group=null;
                for(Project p:projects) if(p.getId()==id) { group=p; break; }
                if(group==null || !group.isMember(me)) throw new CampusException(403,"Join this group to read its chat.");
            } else throw new CampusException("Choose a valid conversation.");
            readTimes.put(me+":"+thread,System.currentTimeMillis());
            markDirty();
            return new Result(messengerJson(me),null,false);
        }

        if (!method.equals("POST")) throw new CampusException(404, "Not found.");
        String body = Json.getString(data, "body");
        if (body.isEmpty()) throw new CampusException("Write a message first.");
        if (body.length() > 1000) throw new CampusException("Message is too long (max 1000 characters).");
        if (!chatLimit.allow(me)) throw new CampusException(429, "You're sending messages too fast. Wait a moment.");
        if (path.equals("/api/messenger/public/send")) {
            publicMessages.add(new ChatEntry(me, "", body, System.currentTimeMillis()));
            trimMessages(publicMessages);
        } else if (path.equals("/api/messenger/direct/send")) {
            String to = Json.getString(data, "to").toLowerCase(java.util.Locale.ROOT);
            if (to.isEmpty() || to.equals(me) || !accounts.exists(to)) throw new CampusException("Choose a valid student to message.");
            attachFileFromMessage(body,me,"dm",to);
            directMessages.add(new ChatEntry(me, to, body, System.currentTimeMillis()));
            trimMessages(directMessages);
        } else throw new CampusException(404, "Not found.");
        markDirty();
        return new Result(messengerJson(me), null, false);
    }


    private synchronized Result routeAdmin(String method, String path, Map<String,Object> data, String me) throws CampusException {
        if (me == null) throw new CampusException(401, "Log in first.");
        String actor = accounts.privilegeFor(me);
        if (!actor.equals("superadmin") && !actor.equals("admin") && !actor.equals("moderator"))
            throw new CampusException(403, "You do not have access to the moderation panel.");
        if (method.equals("GET") && path.equals("/api/admin/overview"))
            return new Result(adminOverviewJson(), null, false);
        if (!method.equals("POST")) throw new CampusException(404, "Not found.");

        String target = rawString(data,"username").trim().toLowerCase(java.util.Locale.ROOT);
        if (path.equals("/api/admin/role")) {
            if (!actor.equals("superadmin")) throw new CampusException(403, "Only the super administrator can appoint staff.");
            accounts.setPrivilege(me,target,rawString(data,"privilege"));
        } else if (path.equals("/api/admin/suspend") || path.equals("/api/admin/restore")) {
            if (!actor.equals("superadmin") && !actor.equals("admin"))
                throw new CampusException(403, "Moderators cannot suspend accounts.");
            String targetPrivilege=accounts.privilegeFor(target);
            if (actor.equals("admin") && !targetPrivilege.equals("user"))
                throw new CampusException(403, "Admins can only suspend regular accounts.");
            int days = 7;
            if (path.equals("/api/admin/suspend")) {
                try { days = data.get("days") instanceof Number ? ((Number)data.get("days")).intValue() : 7; }
                catch (RuntimeException ignored) { days = 7; }
            }
            accounts.setSuspended(me,target,path.equals("/api/admin/suspend"),days);
        } else if (path.equals("/api/admin/delete-user")) {
            if (!actor.equals("superadmin") && !actor.equals("admin")) throw new CampusException(403, "Only admins can delete accounts.");
            if (target.equals(me)) throw new CampusException("You cannot delete your own account.");
            if (actor.equals("admin") && !accounts.privilegeFor(target).equals("user")) throw new CampusException(403, "Admins can only delete regular member accounts.");
            accounts.deleteAccount(me,target);
            profiles.remove(target); savedPosts.remove(target); connections.remove(target); connectionRequests.remove(target); lastSeen.remove(target);
            for (Set<String> values : connections.values()) values.remove(target);
            for (Set<String> values : connectionRequests.values()) values.remove(target);
            directMessages.removeIf(m -> m.from.equals(target) || m.to.equals(target));
            publicMessages.removeIf(m -> m.from.equals(target));
            projects.removeIf(p -> p.isOwner(target));
            for (Project p : projects) p.removeUser(target);
            readTimes.keySet().removeIf(k -> k.startsWith(target+":") || k.contains(":dm:"+target));
            attachments.values().removeIf(f -> f.owner.equals(target) || (f.targetType.equals("dm") && f.target.equals(target)));
        } else if (path.equals("/api/admin/delete-post")) {
            int id;
            try { id = Integer.parseInt(rawString(data,"id")); }
            catch (NumberFormatException e) { throw new CampusException("Choose a valid post."); }
            Project post=find(java.util.Collections.<String,Object>singletonMap("id",Double.valueOf(id)));
            projects.remove(post);
            attachments.values().removeIf(f -> f.targetType.equals("group") && f.target.equals(String.valueOf(id)));
        } else {
            throw new CampusException(404, "Unknown moderation action.");
        }
        markDirty();
        return new Result(adminOverviewJson(), null, false);
    }

    private String adminOverviewJson() {
        StringBuilder b=new StringBuilder("{\"users\":[");
        List<Map<String,Object>> users=accounts.adminAccounts();
        for(int i=0;i<users.size();i++) {
            if(i>0)b.append(',');
            Map<String,Object> u=users.get(i);
            String username=String.valueOf(u.get("username"));
            b.append("{\"username\":").append(Json.quote(username))
             .append(",\"name\":").append(Json.quote(String.valueOf(u.get("name"))))
             .append(",\"role\":").append(Json.quote(String.valueOf(u.get("role"))))
             .append(",\"privilege\":").append(Json.quote(String.valueOf(u.get("privilege"))))
             .append(",\"memberId\":").append(Json.quote(username))
             .append(",\"suspended\":").append(Boolean.TRUE.equals(u.get("suspended")))
             .append(",\"suspendedUntil\":").append(u.get("suspendedUntil") instanceof Number ? ((Number)u.get("suspendedUntil")).longValue() : 0L)
             .append(",\"avatar\":").append(Json.quote(profiles.containsKey(username) ? profiles.get(username).avatar : ""))
             .append(",\"profile\":").append(profiles.containsKey(username) ? profiles.get(username).toPublicJson() : "{}").append('}');
        }
        b.append("],\"posts\":[");
        for(int i=0;i<projects.size();i++) {
            if(i>0)b.append(',');
            Project p=projects.get(i);
            b.append("{\"id\":").append(p.getId()).append(",\"title\":").append(Json.quote(p.getTitle()))
             .append(",\"owner\":").append(Json.quote(p.getOwner())).append('}');
        }
        return b.append("]}").toString();
    }

    /** Returns an authenticated attachment as bytes; the browser never receives a Storage URL. */
    public synchronized Download downloadFile(String id, String sessionToken) throws CampusException {
        String me=accounts.usernameFor(sessionToken);
        if(me==null) throw new CampusException(401,"Log in first.");
        FileAttachment f=attachments.get(id);
        if(f==null || !f.attached) throw new CampusException(404,"That attachment is unavailable.");
        boolean allowed=f.owner.equalsIgnoreCase(me);
        if(f.targetType.equals("dm")) {
            // Either participant in the exact direct-message conversation may download it.
            for(ChatEntry m:directMessages) {
                if(!m.body.equals("[[cc-file:"+id+"]]")) continue;
                boolean sender=m.from.equalsIgnoreCase(me) && m.to.equalsIgnoreCase(f.target);
                boolean recipient=m.to.equalsIgnoreCase(me) && m.from.equalsIgnoreCase(f.owner);
                if(sender || recipient) { allowed=true; break; }
            }
        } else if(f.targetType.equals("group")) {
            try { allowed=allowed || find(java.util.Collections.<String,Object>singletonMap("id",Double.valueOf(Integer.parseInt(f.target)))).isMember(me); }
            catch(Exception ignored) { /* uploader access remains valid */ }
        }
        if(!allowed) throw new CampusException(403,"You don't have access to this attachment.");
        try { return new Download(fileStore.downloadObject(f.path),f.mime,f.name); }
        catch(IOException e) {
            System.err.println("CampusConnect file download failed: "+e.getMessage());
            throw new CampusException(503,"Could not retrieve this file from storage. Please try again.");
        }
    }

    public static final class Download {
        public final byte[] bytes;
        public final String mime;
        public final String name;
        private Download(byte[] bytes,String mime,String name) { this.bytes=bytes; this.mime=mime; this.name=name; }
    }

    /** Receives the authenticated binary body from ApiHandler and streams it to private Storage. */
    public synchronized Result uploadFile(String id, String sessionToken, String mime, byte[] bytes) throws CampusException {
        // ApiHandler passes the session cookie; resolve it here before comparing account ownership.
        String me = accounts.usernameFor(sessionToken);
        if (me == null) throw new CampusException(401, "Log in first.");
        FileAttachment f=attachments.get(id);
        if (f==null || f.attached || !f.owner.equals(me)) throw new CampusException(403,"This upload is not valid for your account.");
        if (bytes==null || bytes.length==0 || bytes.length>10*1024*1024 || bytes.length!=f.size)
            throw new CampusException(400,"The uploaded file size does not match. Please choose the file again.");
        if (mime==null || !mime.equalsIgnoreCase(f.mime))
            throw new CampusException(400,"The file type changed during upload. Please try again.");
        try {
            fileStore.uploadObject(f.path,bytes,f.mime);
            return new Result("{\"uploaded\":true}",null,false);
        } catch(IOException e) {
            System.err.println("CampusConnect file upload failed: "+e.getMessage());
            throw new CampusException(503,"The file could not be stored. Please try again.");
        }
    }

    private synchronized Result routeFiles(String method, String path, Map<String,Object> data, String me) throws CampusException {
        if (me == null) throw new CampusException(401, "Log in first.");
        if (method.equals("POST") && path.equals("/api/files/upload-url")) {
            if (!fileStore.isConfigured()) throw new CampusException(503, "File sharing is not configured.");
            String type=Json.getString(data,"targetType"), target=Json.getString(data,"target");
            if (!type.equals("dm") && !type.equals("group")) throw new CampusException("Choose a valid chat.");
            if (type.equals("dm")) {
                target=target.toLowerCase(java.util.Locale.ROOT);
                if(target.isEmpty() || target.equals(me) || !accounts.exists(target)) throw new CampusException("That conversation does not exist.");
            } else {
                int id; try { id=Integer.parseInt(target); } catch(NumberFormatException e) { throw new CampusException("That group conversation does not exist."); }
                Project group=find(java.util.Collections.<String,Object>singletonMap("id",Double.valueOf(id)));
                if(!group.isMember(me)) throw new CampusException(403,"Join this group to share files.");
                target=String.valueOf(id);
            }
            String name=clean(Json.getString(data,"name"),120).replaceAll("[\\\\/\\\\p{Cntrl}]","_");
            String mime=Json.getString(data,"mime").toLowerCase(java.util.Locale.ROOT);
            long size=Json.getLong(data,"size",0);
            if(name.isEmpty() || size<=0 || size>10L*1024*1024) throw new CampusException("Files must be between 1 byte and 10 MB.");
            if(!java.util.Arrays.asList("image/jpeg","image/png","image/webp","image/gif","application/pdf","text/plain","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/vnd.ms-excel","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","application/vnd.ms-powerpoint","application/vnd.openxmlformats-officedocument.presentationml.presentation").contains(mime))
                throw new CampusException("This file type is not supported.");
            FileAttachment f=new FileAttachment(); f.id=UUID.randomUUID().toString(); f.owner=me; f.targetType=type; f.target=target;
            f.path=me+"/"+f.id; f.name=name; f.mime=mime; f.size=size; f.attached=false;
            attachments.put(f.id,f); markDirty();
            return new Result("{\"id\":"+Json.quote(f.id)+"}",null,false);
        }
        throw new CampusException(404,"Not found.");
    }

    private void attachFileFromMessage(String body,String sender,String type,String target) throws CampusException {
        if(body==null || !body.matches("^\\[\\[cc-file:[0-9a-fA-F-]{36}\\]\\]$")) return;
        String id=body.substring(10,body.length()-2);
        FileAttachment f=attachments.get(id);
        if(f==null || f.attached || !f.owner.equals(sender) || !f.targetType.equals(type) || !f.target.equals(target))
            throw new CampusException(403,"That upload is not valid for this conversation.");
        f.attached=true;
    }

    private String attachmentJson(String body) {
        if(body==null || !body.matches("^\\[\\[cc-file:[0-9a-fA-F-]{36}\\]\\]$")) return "null";
        FileAttachment f=attachments.get(body.substring(10,body.length()-2));
        return f==null || !f.attached ? "null" : "{\"id\":"+Json.quote(f.id)+",\"name\":"+Json.quote(f.name)+",\"mime\":"+Json.quote(f.mime)+",\"size\":"+f.size+"}";
    }

    private static void trimMessages(List<ChatEntry> items) {
        while (items.size() > MAX_SHARED_MESSAGES) items.remove(0);
    }

    private String publicName(String username) {
        Profile p=profiles.get(username);
        return p!=null && !p.name.isEmpty() ? p.name : accounts.displayName(username);
    }

    private String messengerJson(String me) {
        StringBuilder b = new StringBuilder("{\"publicMessages\":[");
        boolean first = true;
        for (ChatEntry e : publicMessages) {
            if (!first) b.append(','); first = false;
            b.append(messageJson(e, me));
        }
        b.append("],\"publicUnread\":").append(unreadPublic(me)).append(",\"groupUnread\":[");
        boolean groupFirst=true;
        for(Project p:projects) if(p.isMember(me)) {
            if(!groupFirst)b.append(','); groupFirst=false;
            long seen=readTimes.getOrDefault(me+":group:"+p.getId(),0L);
            b.append("{\"id\":").append(p.getId()).append(",\"count\":").append(p.unreadCount(me,seen)).append('}');
        }
        b.append("],\"users\":[");
        boolean uf = true;
        for (String username : accounts.usernames()) {
            if (username.equals(me)) continue;
            if (!uf) b.append(','); uf = false;
            b.append("{\"username\":").append(Json.quote(username))
             .append(",\"name\":").append(Json.quote(publicName(username)))
             .append(",\"profile\":").append(profiles.containsKey(username) ? profiles.get(username).toPublicJson() : "null")
             .append(",\"online\":").append(System.currentTimeMillis() - lastSeen.getOrDefault(username, 0L) < 90000L).append('}');
        }
        b.append("],\"directThreads\":[");
        java.util.LinkedHashSet<String> contacts = new java.util.LinkedHashSet<>();
        for (ChatEntry e : directMessages) {
            if (e.from.equals(me)) contacts.add(e.to);
            else if (e.to.equals(me)) contacts.add(e.from);
        }
        first = true;
        for (String contact : contacts) {
            if (!first) b.append(','); first = false;
            long seen=readTimes.getOrDefault(me+":dm:"+contact,0L);
            int unread=0;
            for(ChatEntry e:directMessages) if(e.from.equals(contact) && e.to.equals(me) && e.time>seen) unread++;
            b.append("{\"username\":").append(Json.quote(contact))
             .append(",\"name\":").append(Json.quote(publicName(contact))).append(",\"unread\":").append(unread).append(",\"messages\":[");
            boolean mf = true;
            for (ChatEntry e : directMessages) {
                if ((e.from.equals(me) && e.to.equals(contact)) || (e.from.equals(contact) && e.to.equals(me))) {
                    if (!mf) b.append(','); mf = false;
                    b.append(messageJson(e, me));
                }
            }
            b.append("]}");
        }
        return b.append("]}").toString();
    }

    private int unreadPublic(String me) {
        long seen=readTimes.getOrDefault(me+":public",0L); int count=0;
        for(ChatEntry e:publicMessages) if(!e.from.equals(me) && e.time>seen) count++;
        return count;
    }

    private String messageJson(ChatEntry e, String me) {
        Profile senderProfile = profiles.get(e.from);
        String senderAvatar = senderProfile == null ? "" : senderProfile.avatar;
        return "{\"from\":" + Json.quote(e.from) + ",\"name\":" + Json.quote(publicName(e.from))
                + ",\"avatar\":" + Json.quote(senderAvatar) + ",\"body\":" + Json.quote(e.body) + ",\"attachment\":" + attachmentJson(e.body) + ",\"time\":" + e.time
                + ",\"mine\":" + e.from.equals(me) + "}";
    }

    private synchronized Result routeProjects(String method, String path, Map<String, Object> data, String me)
            throws CampusException {
        if (method.equals("GET") && path.equals("/api/projects")) {
            return new Result(stateJson(me), null, false);
        }
        if (!method.equals("POST")) {
            throw new CampusException(404, "Not found.");
        }
        if (me == null) {
            throw new CampusException(401, "Log in first.");
        }
        switch (path) {
            case "/api/projects": {
                String title = Json.getString(data, "title");
                if (title.isEmpty()) {
                    throw new CampusException("Give your project a title first.");
                }
                if (title.length() > 80) {
                    throw new CampusException("That title is too long (max 80 characters).");
                }
                String description = Json.getString(data, "description");
                if (description.length() > 500) {
                    throw new CampusException("That description is too long (max 500 characters).");
                }
                if (Json.getStrings(data, "skillsNeeded", 30, 50).isEmpty()) {
                    throw new CampusException("Add at least one required skill so students know what your team needs.");
                }
                int owned = 0;
                for (Project p : projects) {
                    if (p.isOwner(me)) {
                        owned++;
                    }
                }
                if (owned >= MAX_PROJECTS_PER_USER) {
                    throw new CampusException("You can own up to " + MAX_PROJECTS_PER_USER + " projects.");
                }
                if (projects.size() >= MAX_PROJECTS) {
                    throw new CampusException(503, "There are too many projects right now.");
                }
                String type = Json.getString(data, "type");
                if (!java.util.Arrays.asList("study", "project", "research", "club", "opportunity", "faculty").contains(type)) {
                    type = "project";
                }
                int spots = Math.max(2, Math.min(200, Json.getInt(data, "spots", 10)));
                String deadline = Json.getString(data, "deadline");
                if (!deadline.isEmpty() && !deadline.matches("\\d{4}-\\d{2}-\\d{2}"))
                    throw new CampusException("Choose a valid deadline date.");
                projects.add(0, new Project(me, title, description, type,
                        Json.getString(data, "course"), Json.getString(data, "meeting"), deadline, spots,
                        Json.getStrings(data, "skillsNeeded", 30, 50),
                        Json.getStrings(data, "tags", 30, 50)));
                break;
            }
            case "/api/projects/save": {
                Project p = find(data);
                Set<Integer> saved = savedPosts.computeIfAbsent(me, k -> new HashSet<>());
                if (Boolean.FALSE.equals(data.get("saved"))) saved.remove(p.getId());
                else saved.add(p.getId());
                break;
            }
            case "/api/projects/report": {
                Project p = find(data);
                String reportKey = me + ":" + p.getId();
                if (reports.containsKey(reportKey)) throw new CampusException("You have already reported this post.");
                reports.put(reportKey, clean(Json.getString(data,"reason"),200));
                break;
            }
            case "/api/projects/join": {
                Project group=find(data);
                group.requestJoin(me);
                break;
            }
            case "/api/projects/approve": {
                Project group=find(data);
                String applicant=Json.getString(data,"username").toLowerCase(java.util.Locale.ROOT);
                if (!accounts.exists(applicant)) throw new CampusException("That account no longer exists.");
                group.approveRequest(me, applicant);
                readTimes.put(applicant+":group:"+group.getId(),System.currentTimeMillis());
                break;
            }
            case "/api/projects/reject": {
                Project group=find(data);
                group.rejectRequest(me, Json.getString(data,"username").toLowerCase(java.util.Locale.ROOT));
                break;
            }
            case "/api/projects/kick": {
                Project group=find(data);
                String member=Json.getString(data,"username").toLowerCase(java.util.Locale.ROOT);
                if (!accounts.exists(member)) throw new CampusException("That account no longer exists.");
                group.removeMember(me, member);
                readTimes.remove(member+":group:"+group.getId());
                break;
            }
            case "/api/projects/leave":
                find(data).leave(me);
                break;
            case "/api/projects/cancel-request": {
                Project group=find(data);
                group.rejectRequest(group.getOwner(), me);
                break;
            }
            case "/api/projects/delete": {
                Project p = find(data);
                if (!p.isOwner(me)) {
                    throw new CampusException(403, "Only the owner can delete this project.");
                }
                projects.remove(p);
                break;
            }
            case "/api/projects/send": {
                Project p = find(data);
                if (!p.isMember(me)) {
                    throw new CampusException(403, "Join this project to chat.");
                }
                if (!chatLimit.allow(me)) {
                    throw new CampusException(429, "You're sending messages too fast. Wait a moment.");
                }
                String groupBody=Json.getString(data,"body");
                attachFileFromMessage(groupBody,me,"group",String.valueOf(p.getId()));
                p.post(me,groupBody);
                break;
            }
            default:
                throw new CampusException(404, "Not found.");
        }
        markDirty();
        return new Result(stateJson(me), null, false);
    }

    private Project find(Map<String, Object> data) throws CampusException {
        int id = Json.getInt(data, "id", -1);
        for (Project p : projects) {
            if (p.getId() == id) {
                return p;
            }
        }
        throw new CampusException(404, "That project doesn't exist.");
    }

    private synchronized String stateJson(String me) {
        StringBuilder sb = new StringBuilder("{\"me\":");
        if (me == null) {
            sb.append("null");
        } else {
            sb.append("{\"username\":").append(Json.quote(me))
                    .append(",\"name\":").append(Json.quote(publicName(me)))
                    .append(",\"role\":").append(Json.quote(accounts.roleFor(me)))
                    .append(",\"privilege\":").append(Json.quote(accounts.privilegeFor(me)))
                    .append(",\"suspended\":").append(accounts.isSuspended(me)).append('}');
        }
        sb.append(",\"projects\":[");
        for (int i = 0; i < projects.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(projects.get(i).toJson(me, accounts));
        }
        sb.append(']');
        if (me != null) {
            sb.append(",\"profile\":");
            Profile own = profiles.get(me);
            sb.append(own == null ? "null" : own.toJson());
            sb.append(",\"savedPostIds\":").append(integerArray(savedPosts.getOrDefault(me, java.util.Collections.emptySet())));
            sb.append(",\"connections\":").append(Json.strings(new ArrayList<>(connections.getOrDefault(me, java.util.Collections.emptySet()))));
            sb.append(",\"sentRequests\":").append(Json.strings(new ArrayList<>(connectionRequests.getOrDefault(me, java.util.Collections.emptySet()))));
            List<String> received = new ArrayList<>();
            for (Map.Entry<String,Set<String>> entry : connectionRequests.entrySet()) if (entry.getValue().contains(me)) received.add(entry.getKey());
            sb.append(",\"receivedRequests\":").append(Json.strings(received));
        }
        return sb.append('}').toString();
    }

    // ================= Saving and loading =================

    private synchronized String toStorageJson() {
        StringBuilder sb = new StringBuilder("{\"version\":1,\"users\":");
        sb.append(accounts.toStorageJson()).append(",\"profiles\":{");
        boolean profileFirst=true;
        for (Map.Entry<String,Profile> entry: profiles.entrySet()) { if(!profileFirst) sb.append(','); profileFirst=false; sb.append(Json.quote(entry.getKey())).append(':').append(entry.getValue().toJson()); }
        sb.append("},\"savedPosts\":{");
        boolean savedFirst=true;
        for(Map.Entry<String,Set<Integer>> entry:savedPosts.entrySet()) { if(!savedFirst) sb.append(','); savedFirst=false; sb.append(Json.quote(entry.getKey())).append(':').append(integerArray(entry.getValue())); }
        sb.append("},\"connections\":{");
        boolean connectionFirst=true;
        for(Map.Entry<String,Set<String>> entry:connections.entrySet()) { if(!connectionFirst) sb.append(','); connectionFirst=false; sb.append(Json.quote(entry.getKey())).append(':').append(Json.strings(new ArrayList<>(entry.getValue()))); }
        sb.append("},\"connectionRequests\":{");
        boolean requestFirst=true;
        for(Map.Entry<String,Set<String>> entry:connectionRequests.entrySet()) { if(!requestFirst) sb.append(','); requestFirst=false; sb.append(Json.quote(entry.getKey())).append(':').append(Json.strings(new ArrayList<>(entry.getValue()))); }
        sb.append("},\"readTimes\":{");
        boolean readFirst=true;
        for(Map.Entry<String,Long> entry:readTimes.entrySet()) { if(!readFirst) sb.append(','); readFirst=false; sb.append(Json.quote(entry.getKey())).append(':').append(entry.getValue()); }
        sb.append("},\"reports\":{");
        boolean reportFirst=true;
        for(Map.Entry<String,String> entry:reports.entrySet()) { if(!reportFirst) sb.append(','); reportFirst=false; sb.append(Json.quote(entry.getKey())).append(':').append(Json.quote(entry.getValue())); }
        sb.append("},\"attachments\":{");
        boolean attachmentFirst=true;
        for(FileAttachment f:attachments.values()) {
            if(!attachmentFirst) sb.append(',');
            attachmentFirst=false;
            sb.append(Json.quote(f.id)).append(':').append(f.toJson());
        }
        sb.append("},\"projects\":[");
        for (int i = 0; i < projects.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(projects.get(i).toStorageJson());
        }
        sb.append("],\"publicMessages\":[");
        appendStoredMessages(sb, publicMessages);
        sb.append("],\"directMessages\":[");
        appendStoredMessages(sb, directMessages);
        return sb.append("]}").toString();
    }

    private static String integerArray(Set<Integer> values) {
        StringBuilder b=new StringBuilder("["); boolean first=true;
        for(Integer value:values) { if(!first)b.append(','); first=false; b.append(value); }
        return b.append(']').toString();
    }

    private static void appendStoredMessages(StringBuilder sb, List<ChatEntry> items) {
        for (int i=0; i<items.size(); i++) {
            ChatEntry e=items.get(i);
            if (i>0) sb.append(',');
            sb.append("{\"from\":").append(Json.quote(e.from))
              .append(",\"to\":").append(Json.quote(e.to))
              .append(",\"body\":").append(Json.quote(e.body))
              .append(",\"time\":").append(e.time).append('}');
        }
    }

    /** Writes the data file now. Also called when the server shuts down. */
    public void saveNow() {
        if (dataFile == null && !remoteStore.isConfigured()) return;
        String json;
        synchronized (this) {
            dirty = false;
            json = toStorageJson();
        }
        if (remoteStore.isConfigured()) {
            try {
                remoteStore.save(json);
                System.out.println("Supabase durable save succeeded.");
                return;
            } catch (IOException e) {
                // Never treat Render's temporary filesystem as a successful backup.
                // Keep the state dirty so the background saver retries Supabase.
                System.err.println("Supabase save failed; will retry without falling back to temporary storage: " + e.getMessage());
                dirty = true;
                return;
            }
        }
        if (dataFile == null) { dirty = true; return; }
        try {
            Path dir = dataFile.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Path temp = dataFile.resolveSibling(dataFile.getFileName() + ".tmp");
            Files.write(temp, json.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temp, dataFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, dataFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("Could not save data: " + e.getMessage());
            dirty = true;
        }
    }

    @SuppressWarnings("unchecked")
    private void load() {
        Map<String,Object> root = null;
        if (remoteStore.isConfigured()) {
            try {
                root = remoteStore.load();
            } catch (IOException e) {
                // Do not start with an empty/stale local snapshot when the durable DB is unavailable.
                throw new IllegalStateException("Could not load CampusConnect data from Supabase; refusing to start with incomplete data.", e);
            }
        }
        if (root == null && dataFile != null && Files.exists(dataFile)) {
            try {
                root = Json.parseObject(new String(Files.readAllBytes(dataFile), StandardCharsets.UTF_8));
                // If Supabase is configured but has no row yet, migrate the existing
                // local snapshot to durable storage on the first saver cycle.
                if (root != null && remoteStore.isConfigured()) dirty = true;
            } catch (IOException | CampusException e) {
                System.err.println("Could not read local data file: " + e.getMessage());
            }
        }
        if (root == null) {
            if (remoteStore.isConfigured()) {
                // Create the initial durable row; later user changes are saved by the same worker.
                dirty = true;
                System.out.println("Supabase is empty; scheduling initial durable snapshot.");
            }
            return;
        }
            Object users = root.get("users");
            if (users instanceof List) {
                accounts.load((List<Object>) users);
            }
            Object savedData=root.get("savedPosts");
            if(savedData instanceof Map) {
                for(Map.Entry<?,?> entry:((Map<?,?>)savedData).entrySet()) if(entry.getKey() instanceof String && entry.getValue() instanceof List) {
                    Set<Integer> ids=new HashSet<>();
                    for(Object value:(List<?>)entry.getValue()) if(value instanceof Double) ids.add(((Double)value).intValue());
                    savedPosts.put((String)entry.getKey(),ids);
                }
            }
            Object connectionData=root.get("connections");
            if(connectionData instanceof Map) for(Map.Entry<?,?> entry:((Map<?,?>)connectionData).entrySet())
                if(entry.getKey() instanceof String && entry.getValue() instanceof List)
                    connections.put((String)entry.getKey(),new HashSet<>(Json.getStrings(java.util.Collections.<String,Object>singletonMap("v",entry.getValue()),"v",5000,40)));
            Object requestData=root.get("connectionRequests");
            if(requestData instanceof Map) for(Map.Entry<?,?> entry:((Map<?,?>)requestData).entrySet())
                if(entry.getKey() instanceof String && entry.getValue() instanceof List)
                    connectionRequests.put((String)entry.getKey(),new HashSet<>(Json.getStrings(java.util.Collections.<String,Object>singletonMap("v",entry.getValue()),"v",5000,40)));
            Object readData=root.get("readTimes");
            if(readData instanceof Map) for(Map.Entry<?,?> entry:((Map<?,?>)readData).entrySet())
                if(entry.getKey() instanceof String && entry.getValue() instanceof Double)
                    readTimes.put((String)entry.getKey(),((Double)entry.getValue()).longValue());
            Object reportData=root.get("reports");
            if(reportData instanceof Map) for(Map.Entry<?,?> entry:((Map<?,?>)reportData).entrySet()) if(entry.getKey() instanceof String && entry.getValue() instanceof String) reports.put((String)entry.getKey(),(String)entry.getValue());
            Object attachmentData=root.get("attachments");
            if(attachmentData instanceof Map) for(Map.Entry<?,?> entry:((Map<?,?>)attachmentData).entrySet()) if(entry.getKey() instanceof String && entry.getValue() instanceof Map) {
                Map<String,Object> m=(Map<String,Object>)entry.getValue(); FileAttachment f=new FileAttachment();
                f.id=Json.getString(m,"id"); f.owner=Json.getString(m,"owner"); f.targetType=Json.getString(m,"targetType"); f.target=Json.getString(m,"target"); f.path=Json.getString(m,"path"); f.name=Json.getString(m,"name"); f.mime=Json.getString(m,"mime"); f.size=Json.getLong(m,"size",0); f.attached=Boolean.TRUE.equals(m.get("attached"));
                if(!f.id.isEmpty() && !f.path.isEmpty() && f.size>0) attachments.put(f.id,f);
            }
            Object profileData=root.get("profiles");
            if(profileData instanceof Map) {
                for(Map.Entry<?,?> entry: ((Map<?,?>)profileData).entrySet()) {
                    if(entry.getKey() instanceof String && entry.getValue() instanceof Map) {
                        Map<String,Object> m=(Map<String,Object>)entry.getValue(); Profile p=new Profile();
                        p.name=Json.getString(m,"name"); p.handle=Json.getString(m,"handle"); p.role=Json.getString(m,"role").equals("teacher")?"teacher":"student"; p.designation=Json.getString(m,"designation"); p.researchAreas=Json.getStrings(m,"researchAreas",20,50); p.expertise=Json.getStrings(m,"expertise",20,50); p.university=Json.getString(m,"university"); p.department=Json.getString(m,"department");
                        p.year=Json.getString(m,"year"); p.bio=Json.getString(m,"bio"); p.github=Json.getString(m,"github");
                        p.linkedin=Json.getString(m,"linkedin"); p.portfolio=Json.getString(m,"portfolio"); p.facebook=Json.getString(m,"facebook"); p.whatsapp=Json.getString(m,"whatsapp"); p.instagram=Json.getString(m,"instagram"); p.x=Json.getString(m,"x"); p.phone=Json.getString(m,"phone"); p.avatar=Json.getString(m,"avatar");
                        p.skills=Json.getStrings(m,"skills",20,50); p.interests=Json.getStrings(m,"interests",20,50); p.lookingFor=Json.getStrings(m,"lookingFor",10,60);
                        if(p.role.equals("teacher")){if(p.expertise.isEmpty())p.expertise=p.skills;if(p.researchAreas.isEmpty())p.researchAreas=p.interests;}
                        profiles.put((String)entry.getKey(),p);
                    }
                }
            }
            loadMessages(root.get("publicMessages"), publicMessages);
            loadMessages(root.get("directMessages"), directMessages);
            Object items = root.get("projects");
            if (items instanceof List) {
                for (Object item : (List<Object>) items) {
                    if (item instanceof Map) {
                        Project p = Project.fromMap((Map<String, Object>) item);
                        if (!p.getOwner().isEmpty() && !p.getTitle().isEmpty()) {
                            projects.add(p);
                        }
                    }
                }
            }
            System.out.println("Loaded " + projects.size() + " project(s) from " + dataFile);

    }
    
    @SuppressWarnings("unchecked")
    private static void loadMessages(Object raw, List<ChatEntry> target) {
        if (!(raw instanceof List)) return;
        for (Object item : (List<Object>) raw) {
            if (!(item instanceof Map) || target.size() >= MAX_SHARED_MESSAGES) continue;
            Map<String,Object> m=(Map<String,Object>) item;
            String from=Json.getString(m,"from"), to=Json.getString(m,"to"), body=Json.getString(m,"body");
            if (!from.isEmpty() && !body.isEmpty()) target.add(new ChatEntry(from,to,body,Json.getLong(m,"time",System.currentTimeMillis())));
        }
    }
}

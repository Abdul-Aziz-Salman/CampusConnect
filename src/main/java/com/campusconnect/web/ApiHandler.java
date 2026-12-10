package com.campusconnect.web;

import com.campusconnect.service.CampusStore;
import com.campusconnect.service.SessionManager;
import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Handles every request that starts with /api/. */
public class ApiHandler implements HttpHandler {
    private static final int MAX_BODY = 512 * 1024;
    private static final int MAX_FILE_BODY = 10 * 1024 * 1024;
    private static final String VISITOR_COOKIE = "cc_visitor";
    private static final String SESSION_COOKIE = "cc_session";

    private final SessionManager sessions;
    private final ProjectApi projects;
    private final boolean publicMode;
    private final int port;

    // Limits are per IP address. They are generous because a campus Wi-Fi can share one address.
    private final RateLimiter general = new RateLimiter(1500, 60_000);
    private final RateLimiter writes = new RateLimiter(120, 60_000);
    private final RateLimiter logins = new RateLimiter(30, 10 * 60_000);

    public ApiHandler(SessionManager sessions, ProjectApi projects, boolean publicMode, int port) {
        this.sessions = sessions;
        this.projects = projects;
        this.publicMode = publicMode;
        this.port = port;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            Http.checkRequest(exchange, publicMode, port);
            Http.secureHeaders(exchange, publicMode);
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if (!method.equals("GET") && !method.equals("POST") && !method.equals("DELETE")) {
                throw new CampusException(405, "Method not allowed.");
            }
            String ip = Http.clientIp(exchange, publicMode);
            if (!general.allow(ip)) {
                throw new CampusException(429, "Too many requests. Slow down a little.");
            }
            if (!method.equals("GET") && !writes.allow(ip)) {
                throw new CampusException(429, "Too many changes in a short time. Wait a minute.");
            }
            if ((path.equals("/api/auth/login") || path.equals("/api/auth/register")) && !logins.allow(ip)) {
                throw new CampusException(429, "Too many sign-in attempts from this network. Try again later.");
            }
            if (method.equals("GET") && path.startsWith("/api/files/download/")) {
                String id=path.substring("/api/files/download/".length());
                if(id.isEmpty() || id.contains("/")) throw new CampusException(400,"Invalid attachment ID.");
                ProjectApi.Download file=projects.downloadFile(id,Http.cookie(exchange,SESSION_COOKIE));
                String safeName=file.name.replaceAll("[\\\\r\\\\n\\\\\\\"]","_");
                String encodedName=java.net.URLEncoder.encode(safeName,java.nio.charset.StandardCharsets.UTF_8).replace("+","%20");
                exchange.getResponseHeaders().set("Content-Disposition","attachment; filename=\"download\"; filename*=UTF-8''"+encodedName);
                Http.send(exchange,200,file.mime==null || file.mime.isEmpty()?"application/octet-stream":file.mime,file.bytes);
                return;
            }
            if (method.equals("POST") && path.startsWith("/api/files/upload/")) {
                String id = path.substring("/api/files/upload/".length());
                if (id.isEmpty() || id.contains("/")) throw new CampusException(400, "Invalid upload ID.");
                String mime = exchange.getRequestHeaders().getFirst("Content-Type");
                byte[] bytes = readBinaryBody(exchange, MAX_FILE_BODY);
                ProjectApi.Result result = projects.uploadFile(id, Http.cookie(exchange, SESSION_COOKIE), mime, bytes);
                Http.sendJson(exchange, 200, result.json);
                return;
            }
            if (method.equals("POST")) {
                String type = exchange.getRequestHeaders().getFirst("Content-Type");
                if (type == null || !type.startsWith("application/json")) {
                    throw new CampusException(415, "Send JSON.");
                }
            }
            Map<String, Object> data = method.equals("POST")
        ? Json.parseObject(readBody(exchange))
        : java.util.Collections.emptyMap();
            boolean secure = Http.isSecure(exchange, publicMode);

            if (ProjectApi.handles(path)) {
                ProjectApi.Result result = projects.route(method, path, data, Http.cookie(exchange, SESSION_COOKIE));
                if (result.newToken != null) {
                    Http.setCookie(exchange, SESSION_COOKIE, result.newToken, 14L * 24 * 3600, secure);
                } else if (result.clearToken) {
                    Http.setCookie(exchange, SESSION_COOKIE, "", 0, secure);
                }
                Http.sendJson(exchange, 200, result.json);
                return;
            }

            // All remaining application data endpoints require a valid account session.
            if (!projects.isAuthenticated(Http.cookie(exchange, SESSION_COOKIE))) {
                throw new CampusException(401, "Please log in to use CampusConnect.");
            }

            CampusStore store = sessions.find(Http.cookie(exchange, VISITOR_COOKIE));
            if (store == null) {
                String id = sessions.newId();
                store = sessions.add(id);
                Http.setCookie(exchange, VISITOR_COOKIE, id, 30L * 24 * 3600, secure);
            }
            Http.sendJson(exchange, 200, route(store, method, path, data));
        } catch (CampusException e) {
            Http.sendError(exchange, e.getStatus(), e.getMessage());
        } catch (Exception e) {
            e.printStackTrace();
            Http.sendError(exchange, 500, "Something went wrong on the server.");
        }
    }

    private String route(CampusStore store, String method, String path, Map<String, Object> data)
            throws CampusException {
        if (method.equals("GET") && path.equals("/api/state")) {
            return store.stateJson(null);
        }
        if (method.equals("POST")) {
            switch (path) {
                case "/api/profile": store.saveProfile(data); return store.stateJson(null);
                case "/api/students": store.addStudent(data); return store.stateJson(null);
                case "/api/teachers": store.addTeacher(data); return store.stateJson(null);
                case "/api/posts": store.addPost(data); return store.stateJson(null);
                case "/api/join": store.join(data); return store.stateJson(null);
                case "/api/leave": store.leave(data); return store.stateJson(null);
                case "/api/connect": store.connect(data); return store.stateJson(null);
                case "/api/disconnect": store.disconnect(data); return store.stateJson(null);
                case "/api/chat": store.sendChat(data); return store.stateJson(null);
                case "/api/demo/send": store.sendDemo(data); return store.stateJson(null);
                case "/api/demo/clear": store.clearDemo(); return store.stateJson(null);
                case "/api/demo/script": store.loadScript(data); return store.stateJson(null);
                case "/api/demo/pair": {
                    int[] pair = store.addPair();
                    return store.stateJson("\"pair\":[" + pair[0] + "," + pair[1] + "]");
                }
                default: break;
            }
        }
        if (method.equals("DELETE")) {
            if (path.startsWith("/api/students/")) {
                store.removeStudent(idFrom(path));
                return store.stateJson(null);
            }
            if (path.startsWith("/api/teachers/")) {
                store.removeTeacher(idFrom(path));
                return store.stateJson(null);
            }
            if (path.startsWith("/api/posts/")) {
                store.removePost(idFrom(path));
                return store.stateJson(null);
            }
        }
        throw new CampusException(404, "Not found.");
    }

    private static int idFrom(String path) throws CampusException {
        try {
            return Integer.parseInt(path.substring(path.lastIndexOf('/') + 1));
        } catch (NumberFormatException e) {
            throw new CampusException("Bad id.");
        }
    }

    private static byte[] readBinaryBody(HttpExchange exchange, int limit) throws IOException, CampusException {
        String length = exchange.getRequestHeaders().getFirst("Content-Length");
        if (length != null) {
            try {
                if (Long.parseLong(length.trim()) > limit) throw new CampusException(413, "Files must be 10 MB or smaller.");
            } catch (NumberFormatException e) { throw new CampusException("Bad Content-Length."); }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        try (InputStream in = exchange.getRequestBody()) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                if (out.size() > limit) throw new CampusException(413, "Files must be 10 MB or smaller.");
            }
        }
        return out.toByteArray();
    }

    private static String readBody(HttpExchange exchange) throws IOException, CampusException {
        String length = exchange.getRequestHeaders().getFirst("Content-Length");
        if (length != null) {
            try {
                if (Long.parseLong(length.trim()) > MAX_BODY) {
                    throw new CampusException(413, "Request is too big.");
                }
            } catch (NumberFormatException e) {
                throw new CampusException("Bad Content-Length.");
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        try (InputStream in = exchange.getRequestBody()) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                if (out.size() > MAX_BODY) {
                    throw new CampusException(413, "Request is too big.");
                }
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}

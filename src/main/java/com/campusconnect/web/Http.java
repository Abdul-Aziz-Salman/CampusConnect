package com.campusconnect.web;

import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Small helpers shared by the two handlers: safety checks, cookies and replies. */
public class Http {
    private static final String CSP = "default-src 'self'; "
            + "script-src 'self' 'unsafe-inline'; "
            + "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; "
            + "font-src https://fonts.gstatic.com; "
            + "img-src 'self' data:; connect-src 'self' https://*.supabase.co; manifest-src 'self'; worker-src 'self'; "
            + "frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

    private Http() {
    }

    /**
     * Rejects requests that did not come from our own page.
     * Local mode: the Host must be localhost. Online mode: if ALLOWED_HOST is set, the Host must match it.
     * In both modes an Origin header (sent by browsers on POST/DELETE) must match the Host.
     */
    public static void checkRequest(HttpExchange exchange, boolean publicMode, int port) throws CampusException {
        String host = exchange.getRequestHeaders().getFirst("Host");
        if (host == null || host.isEmpty()) {
            throw new CampusException(400, "Missing Host header.");
        }
        if (!publicMode) {
            if (!(host.equals("localhost:" + port) || host.equals("127.0.0.1:" + port))) {
                throw new CampusException(403, "Open the app at http://localhost:" + port);
            }
        } else {
            String allowed = System.getenv("ALLOWED_HOST");
            if (allowed != null && !allowed.isEmpty() && !host.equalsIgnoreCase(allowed)) {
                throw new CampusException(403, "Unknown host.");
            }
        }
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (origin != null && !originMatches(origin, host)) {
            throw new CampusException(403, "Requests from other sites are not allowed.");
        }
    }

    /** True when the Origin ("https://site.com") is the same site as the Host header ("site.com"). */
    public static boolean originMatches(String origin, String host) {
        int i = origin.indexOf("://");
        if (i < 0) {
            return false;
        }
        String scheme = origin.substring(0, i);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return false;
        }
        return origin.substring(i + 3).equalsIgnoreCase(host);
    }

    /** Online hosts put one proxy in front of us, and it adds the real client address last. */
    public static String clientIp(HttpExchange exchange, boolean publicMode) {
        if (publicMode) {
            String forwarded = exchange.getRequestHeaders().getFirst("X-Forwarded-For");
            if (forwarded != null && !forwarded.isEmpty()) {
                String[] parts = forwarded.split(",");
                String last = parts[parts.length - 1].trim();
                if (!last.isEmpty() && last.length() <= 64) {
                    return last;
                }
            }
        }
        return exchange.getRemoteAddress().getAddress().getHostAddress();
    }

    /** True when the visitor reached the proxy over HTTPS (so cookies may be marked Secure). */
    public static boolean isSecure(HttpExchange exchange, boolean publicMode) {
        if (!publicMode) {
            return false;
        }
        String proto = exchange.getRequestHeaders().getFirst("X-Forwarded-Proto");
        return proto != null && proto.split(",")[0].trim().equalsIgnoreCase("https");
    }

    /** Adds HSTS when the visitor is on HTTPS. Call before sending the reply. */
    public static void secureHeaders(HttpExchange exchange, boolean publicMode) {
        if (isSecure(exchange, publicMode)) {
            exchange.getResponseHeaders().set("Strict-Transport-Security", "max-age=31536000");
        }
    }

    public static String cookie(HttpExchange exchange, String name) {
        List<String> headers = exchange.getRequestHeaders().get("Cookie");
        if (headers == null) {
            return null;
        }
        for (String header : headers) {
            for (String part : header.split(";")) {
                String item = part.trim();
                int eq = item.indexOf('=');
                if (eq > 0 && item.substring(0, eq).equals(name)) {
                    return item.substring(eq + 1);
                }
            }
        }
        return null;
    }

    public static void setCookie(HttpExchange exchange, String name, String value, long maxAgeSeconds,
                                 boolean secure) {
        exchange.getResponseHeaders().add("Set-Cookie", name + "=" + value + "; Path=/; Max-Age=" + maxAgeSeconds
                + "; HttpOnly; SameSite=Strict" + (secure ? "; Secure" : ""));
    }

    public static void send(HttpExchange exchange, int status, String contentType, byte[] bytes) throws IOException {
        send(exchange, status, contentType, bytes, "no-store");
    }

    public static void send(HttpExchange exchange, int status, String contentType, byte[] bytes,
                            String cacheControl) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", contentType);
        headers.set("Cache-Control", cacheControl);
        headers.set("X-Content-Type-Options", "nosniff");
        boolean onboardingPage = "/onboarding.html".equals(exchange.getRequestURI().getPath());
        headers.set("X-Frame-Options", onboardingPage ? "SAMEORIGIN" : "DENY");
        headers.set("Referrer-Policy", "same-origin");
        headers.set("Content-Security-Policy", onboardingPage
                ? CSP.replace("frame-ancestors 'none'", "frame-ancestors 'self'") : CSP);
        if (bytes.length == 0) {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    public static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    public static void sendError(HttpExchange exchange, int status, String message) throws IOException {
        sendJson(exchange, status, "{\"error\":" + Json.quote(message) + "}");
    }
}

package com.campusconnect.service;

import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Optional durable JSON-state storage using Supabase's PostgREST API.
 * Configure SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY on the server only.
 */
public final class SupabasePersistence {
    private final String url = trimSlash(System.getenv("SUPABASE_URL"));
    private final String key = value(System.getenv("SUPABASE_SERVICE_ROLE_KEY"));
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8)).build();

    public boolean isConfigured() {
        return !url.isEmpty() && !key.isEmpty();
    }

    @SuppressWarnings("unchecked")
    public Map<String,Object> load() throws IOException {
        if (!isConfigured()) return null;
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url
                + "/rest/v1/campusconnect_state?id=eq.1&select=data"))
                .timeout(Duration.ofSeconds(15))
                .header("apikey", key);
        // Supabase sb_secret keys are opaque API keys, not JWT bearer tokens.
        if (!key.startsWith("sb_secret_")) builder.header("Authorization", "Bearer " + key);
        HttpRequest request = builder.GET().build();
        HttpResponse<String> response = send(request);
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("Supabase load failed with HTTP " + response.statusCode());
        try {
            List<Object> rows = Json.parseArray(response.body());
            if (rows.isEmpty() || !(rows.get(0) instanceof Map)) return null;
            Object data = ((Map<String,Object>) rows.get(0)).get("data");
            return data instanceof Map ? (Map<String,Object>) data : null;
        } catch (CampusException e) {
            throw new IOException("Supabase returned invalid JSON.", e);
        }
    }

    public void save(String json) throws IOException {
        if (!isConfigured()) return;
        String body = "{\"id\":1,\"data\":" + json + "}";
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url
                + "/rest/v1/campusconnect_state?on_conflict=id"))
                .timeout(Duration.ofSeconds(20))
                .header("apikey", key)
                .header("Content-Type", "application/json")
                .header("Prefer", "resolution=merge-duplicates,return=minimal");
        // Keep Bearer auth only for legacy JWT-based service_role keys.
        if (!key.startsWith("sb_secret_")) builder.header("Authorization", "Bearer " + key);
        HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = send(request);
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("Supabase save failed with HTTP " + response.statusCode());
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Supabase request was interrupted.", e);
        }
    }

    private static String value(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimSlash(String value) {
        String v = value(value);
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }
}

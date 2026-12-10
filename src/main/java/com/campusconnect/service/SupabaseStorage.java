package com.campusconnect.service;

import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** Server-only access to the private CampusConnect Supabase Storage bucket. */
public final class SupabaseStorage {
    private static final String BUCKET = "campusconnect-files";
    private final String base = trimSlash(System.getenv("SUPABASE_URL"));
    private final String key = value(System.getenv("SUPABASE_SERVICE_ROLE_KEY"));
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public boolean isConfigured() { return !base.isEmpty() && !key.isEmpty(); }

    public String createUploadUrl(String objectPath) throws IOException {
        requireConfigured();
        String endpoint = base + "/storage/v1/object/upload/sign/" + BUCKET + "/" + encodePath(objectPath);
        HttpRequest request = request(endpoint).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        Map<String,Object> data = sendJson(request);
        String relative = Json.getString(data, "url");
        String token = Json.getString(data, "token");
        if (relative.isEmpty() || token.isEmpty()) throw new IOException("Supabase did not return a complete signed upload URL.");
        String signedUrl = relative.startsWith("http") ? relative : base + relative;
        // The Storage REST endpoint returns the URL path and the signed token separately.
        // A raw PUT without this token is rejected by Storage (often surfaced as "Failed to fetch").
        return signedUrl + (signedUrl.contains("?") ? "&" : "?") + "token="
                + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    /** Upload bytes server-to-server so browsers never need cross-origin Storage access. */
    public void uploadObject(String objectPath, byte[] bytes, String mime) throws IOException {
        requireConfigured();
        String endpoint = base + "/storage/v1/object/" + BUCKET + "/" + encodePath(objectPath);
        HttpRequest request = request(endpoint).header("Content-Type", mime)
                .header("x-upsert", "false")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IOException("Supabase Storage upload failed with HTTP " + response.statusCode()
                        + (response.body().isEmpty() ? "" : ": " + response.body()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Supabase Storage upload was interrupted.", e);
        }
    }

    /** Fetch a private object server-to-server for a same-origin authenticated download. */
    public byte[] downloadObject(String objectPath) throws IOException {
        requireConfigured();
        String endpoint=base+"/storage/v1/object/"+BUCKET+"/"+encodePath(objectPath);
        HttpRequest request=request(endpoint).GET().build();
        try {
            HttpResponse<byte[]> response=client.send(request,HttpResponse.BodyHandlers.ofByteArray());
            if(response.statusCode()<200 || response.statusCode()>=300) {
                String detail=new String(response.body(),StandardCharsets.UTF_8);
                throw new IOException("Supabase Storage download failed with HTTP "+response.statusCode()
                        +(detail.isEmpty()?"":": "+detail));
            }
            return response.body();
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Supabase Storage download was interrupted.",e);
        }
    }

    public String createDownloadUrl(String objectPath, String downloadName) throws IOException {
        requireConfigured();
        String endpoint = base + "/storage/v1/object/sign/" + BUCKET + "/" + encodePath(objectPath);
        String body = "{\"expiresIn\":60,\"download\":" + Json.quote(downloadName) + "}";
        HttpRequest request = request(endpoint).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        Map<String,Object> data = sendJson(request);
        String relative = Json.getString(data, "signedURL");
        if (relative.isEmpty()) throw new IOException("Supabase did not return a signed download URL.");
        return relative.startsWith("http") ? relative : base + relative;
    }

    private HttpRequest.Builder request(String endpoint) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(15))
                .header("apikey", key);
        if (!key.startsWith("sb_secret_")) b.header("Authorization", "Bearer " + key);
        return b;
    }

    @SuppressWarnings("unchecked")
    private Map<String,Object> sendJson(HttpRequest request) throws IOException {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IOException("Supabase Storage request failed with HTTP " + response.statusCode());
            return Json.parseObject(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Supabase Storage request was interrupted.", e);
        } catch (CampusException e) {
            throw new IOException("Supabase Storage returned invalid JSON.", e);
        }
    }

    private void requireConfigured() throws IOException {
        if (!isConfigured()) throw new IOException("File sharing is not configured on the server.");
    }

    private static String encodePath(String path) {
        String[] parts=path.split("/",-1);
        StringBuilder encoded=new StringBuilder();
        for(int i=0;i<parts.length;i++){if(i>0)encoded.append('/');encoded.append(URLEncoder.encode(parts[i],StandardCharsets.UTF_8).replace("+","%20"));}
        return encoded.toString();
    }
    private static String value(String v) { return v == null ? "" : v.trim(); }
    private static String trimSlash(String v) {
        String s = value(v);
        while (s.endsWith("/")) s = s.substring(0, s.length()-1);
        return s;
    }
}
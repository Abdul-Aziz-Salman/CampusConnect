package com.campusconnect;

import com.campusconnect.service.SessionManager;
import com.campusconnect.web.ApiHandler;
import com.campusconnect.web.ProjectApi;
import com.campusconnect.web.StaticHandler;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.Executors;

/**
 * Starts the CampusConnect web server.
 * On your computer:  java Main          (only you can open it, at http://localhost:8080)
 * Online (Docker):   the host sets PORT, so the server is open to the internet.
 * Optional settings (environment variables): DATA_FILE (where to save), ALLOWED_HOST (your domain).
 */
public class Main {
    public static void main(String[] args) throws IOException {
        String portVariable = System.getenv("PORT");
        boolean publicMode = portVariable != null && !portVariable.isEmpty();
        // Render's filesystem is ephemeral. Keep the site available while durable storage is configured.
        if (publicMode) {
            boolean durableConfigured = System.getenv("SUPABASE_URL") != null && !System.getenv("SUPABASE_URL").trim().isEmpty()
                    && System.getenv("SUPABASE_SERVICE_ROLE_KEY") != null && !System.getenv("SUPABASE_SERVICE_ROLE_KEY").trim().isEmpty();
            System.out.println(durableConfigured ? "Durable Supabase storage is configured."
                    : "WARNING: Supabase durable storage is NOT configured; data may not survive redeploys.");
        }
        int port = 8080;
        try {
            if (publicMode) {
                port = Integer.parseInt(portVariable.trim());
            } else if (args.length > 0) {
                port = Integer.parseInt(args[0]);
            }
        } catch (NumberFormatException e) {
            System.out.println("The port must be a number.");
            return;
        }

        Path web = Paths.get("web");
        for (String name : StaticHandler.requiredFiles()) {
            if (!Files.exists(web.resolve(name))) {
                System.out.println("Can't find web/" + name + ". Run this from the CampusConnect folder.");
                return;
            }
        }

        // Drop connections that are too slow, so a few idle clients can't tie up the server.
        System.setProperty("sun.net.httpserver.maxReqTime", "30");
        System.setProperty("sun.net.httpserver.maxRspTime", "60");

        String dataVariable = System.getenv("DATA_FILE");
        Path dataFile = Paths.get(dataVariable != null && !dataVariable.isEmpty()
                ? dataVariable : "data/campusconnect.json");
        ProjectApi projects = new ProjectApi(dataFile);

        InetSocketAddress address = publicMode
                ? new InetSocketAddress(port)
                : new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
        HttpServer server = HttpServer.create(address, 0);
        server.createContext("/api/", new ApiHandler(new SessionManager(), projects, publicMode, port));
        server.createContext("/", new StaticHandler(web, publicMode, port));
        server.setExecutor(Executors.newFixedThreadPool(16));
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(projects::saveNow));

        System.out.println("CampusConnect is running!");
        System.out.println("Saving data to " + dataFile);
        if (publicMode) {
            System.out.println("Listening on port " + port + " (online mode).");
        } else {
            System.out.println("Open this in your browser:  http://localhost:" + port);
            System.out.println("Press Ctrl+C to stop.");
        }
    }
}

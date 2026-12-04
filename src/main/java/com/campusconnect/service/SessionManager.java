package com.campusconnect.service;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gives every visitor their own CampusStore (Discover, People, Inbox, Activity).
 * It is a small LRU cache: when there are too many visitors, the one unused longest is forgotten.
 */
public class SessionManager {
    private static final int MAX_VISITORS = 1000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, CampusStore> stores = new LinkedHashMap<String, CampusStore>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CampusStore> eldest) {
            return size() > MAX_VISITORS;
        }
    };

    public static boolean isValidId(String id) {
        return id != null && id.matches("[0-9a-f]{32}");
    }

    public synchronized String newId() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /** The visitor's store, or null if this id was never issued by us (or was forgotten). */
    public synchronized CampusStore find(String id) {
        return isValidId(id) ? stores.get(id) : null;
    }

    public synchronized CampusStore add(String id) {
        CampusStore store = new CampusStore();
        stores.put(id, store);
        return store;
    }
}

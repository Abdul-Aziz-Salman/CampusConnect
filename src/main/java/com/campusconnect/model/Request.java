package com.campusconnect.model;

import com.campusconnect.util.Json;

/** A note plus a time: used for "joined a post" and "connection request sent". */
public class Request {
    private final String note;
    private final long time;

    public Request(String note) {
        this.note = note;
        this.time = System.currentTimeMillis();
    }

    public String toJson(String timeKey) {
        return "{\"note\":" + Json.quote(note) + ",\"" + timeKey + "\":" + time + "}";
    }
}

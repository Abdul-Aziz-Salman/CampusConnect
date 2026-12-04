package com.campusconnect.model;

import com.campusconnect.util.Json;
import com.campusconnect.util.JsonSerializable;

public class ChatMessage implements JsonSerializable {
    private final String sender;
    private final String body;
    private final long createdAt;
    private final boolean mine;

    public ChatMessage(String sender, String body, boolean mine) {
        this.sender = sender;
        this.body = body;
        this.mine = mine;
        this.createdAt = System.currentTimeMillis();
    }

    @Override
    public String toJson() {
        return "{\"sender\":" + Json.quote(sender) + ",\"body\":" + Json.quote(body)
                + ",\"createdAt\":" + createdAt + ",\"mine\":" + mine + "}";
    }
}

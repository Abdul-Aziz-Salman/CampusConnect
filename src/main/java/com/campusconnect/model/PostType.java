package com.campusconnect.model;

import com.campusconnect.util.CampusException;

public enum PostType {
    STUDY("study", "Study group"),
    PROJECT("project", "Project team"),
    RESEARCH("research", "Research"),
    CLUB("club", "Club"),
    OPPORTUNITY("opportunity", "Opportunity"),
    FACULTY("faculty", "Research partner call");

    private final String key;
    private final String label;

    PostType(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String getKey() {
        return key;
    }

    public String getLabel() {
        return label;
    }

    public static PostType fromKey(String key) throws CampusException {
        for (PostType type : values()) {
            if (type.key.equals(key)) {
                return type;
            }
        }
        throw new CampusException("Unknown post type.");
    }
}

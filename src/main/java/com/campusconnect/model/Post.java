package com.campusconnect.model;

import com.campusconnect.util.Json;
import com.campusconnect.util.JsonSerializable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Post implements JsonSerializable {
    private final int id;
    private final PostType type;
    private final String authorRole;
    private final String author;
    private final String title;
    private final String description;
    private final String course;
    private final String meeting;
    private final List<String> skillsNeeded;
    private final List<String> tags;
    private final int spots;
    private final int baseJoins; // people who already joined before you
    private final long createdAt;

    public Post(int id, PostType type, String authorRole, String author, String title,
                String description, String course, String meeting, List<String> skillsNeeded,
                List<String> tags, int spots, int baseJoins) {
        this.id = id;
        this.type = type;
        this.authorRole = authorRole;
        this.author = author;
        this.title = title;
        this.description = description;
        this.course = course;
        this.meeting = meeting;
        this.skillsNeeded = Collections.unmodifiableList(new ArrayList<>(skillsNeeded));
        this.tags = Collections.unmodifiableList(new ArrayList<>(tags));
        this.spots = spots;
        this.baseJoins = baseJoins;
        this.createdAt = System.currentTimeMillis();
    }

    public int getId() {
        return id;
    }

    public PostType getType() {
        return type;
    }

    public String getAuthorRole() {
        return authorRole;
    }

    public String getDescription() {
        return description;
    }

    public String getMeeting() {
        return meeting;
    }

    public int getSpots() {
        return spots;
    }

    public int getBaseJoins() {
        return baseJoins;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public String getAuthor() {
        return author;
    }

    public String getTitle() {
        return title;
    }

    public String getCourse() {
        return course;
    }

    public List<String> getSkillsNeeded() {
        return skillsNeeded;
    }

    public List<String> getTags() {
        return tags;
    }

    public boolean isFull() {
        return spots - baseJoins <= 0;
    }

    @Override
    public String toJson() {
        return "{\"id\":" + id
                + ",\"type\":" + Json.quote(type.getKey())
                + ",\"authorRole\":" + Json.quote(authorRole)
                + ",\"author\":" + Json.quote(author)
                + ",\"title\":" + Json.quote(title)
                + ",\"description\":" + Json.quote(description)
                + ",\"course\":" + Json.quote(course)
                + ",\"meeting\":" + Json.quote(meeting)
                + ",\"skillsNeeded\":" + Json.strings(skillsNeeded)
                + ",\"tags\":" + Json.strings(tags)
                + ",\"spots\":" + spots
                + ",\"baseJoins\":" + baseJoins
                + ",\"createdAt\":" + createdAt + "}";
    }
}

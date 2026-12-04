package com.campusconnect.model;

import com.campusconnect.util.Json;
import com.campusconnect.util.JsonSerializable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Base class for everyone on CampusConnect. Student and Teacher extend it. */
public abstract class Person implements JsonSerializable {
    private final int id;
    private final String name;
    private final String university;
    private final String department;
    private final String bio;
    private final List<String> skills;
    private final List<String> interests;
    private final List<String> lookingFor;

    public Person(int id, String name, String university, String department, String bio,
                  List<String> skills, List<String> interests, List<String> lookingFor) {
        this.id = id;
        this.name = name;
        this.university = university;
        this.department = department;
        this.bio = bio;
        this.skills = Collections.unmodifiableList(new ArrayList<>(skills));
        this.interests = Collections.unmodifiableList(new ArrayList<>(interests));
        this.lookingFor = Collections.unmodifiableList(new ArrayList<>(lookingFor));
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getUniversity() {
        return university;
    }

    public String getBio() {
        return bio;
    }

    public String getDepartment() {
        return department;
    }

    public List<String> getSkills() {
        return skills;
    }

    public List<String> getInterests() {
        return interests;
    }

    public List<String> getLookingFor() {
        return lookingFor;
    }

    /** "student" or "teacher". Each subclass decides (polymorphism). */
    public abstract String getRole();

    /** Only students have a year of study. */
    public String getYear() {
        return "";
    }

    /** Everything CampusBot can search in. */
    public List<String> searchFields() {
        List<String> fields = new ArrayList<>();
        fields.add(name);
        fields.add(department);
        fields.addAll(skills);
        fields.addAll(interests);
        fields.addAll(lookingFor);
        return fields;
    }

    protected String commonJson() {
        return "\"id\":" + id
                + ",\"name\":" + Json.quote(name)
                + ",\"university\":" + Json.quote(university)
                + ",\"department\":" + Json.quote(department)
                + ",\"bio\":" + Json.quote(bio);
    }

    /** The shape the "Your profile" screen expects. */
    public String toProfileJson() {
        return "{" + commonJson()
                + ",\"role\":" + Json.quote(getRole())
                + ",\"year\":" + Json.quote(getYear())
                + ",\"skills\":" + Json.strings(skills)
                + ",\"interests\":" + Json.strings(interests)
                + ",\"lookingFor\":" + Json.strings(lookingFor) + "}";
    }
}

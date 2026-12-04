package com.campusconnect.model;

import com.campusconnect.util.Json;

import java.util.List;

public class Student extends Person {
    private final String year;

    public Student(int id, String name, String university, String department, String year,
                   String bio, List<String> skills, List<String> interests,
                   List<String> lookingFor) {
        super(id, name, university, department, bio, skills, interests, lookingFor);
        this.year = year;
    }

    @Override
    public String getRole() {
        return "student";
    }

    @Override
    public String getYear() {
        return year;
    }

    @Override
    public String toJson() {
        return "{" + commonJson()
                + ",\"year\":" + Json.quote(year)
                + ",\"skills\":" + Json.strings(getSkills())
                + ",\"interests\":" + Json.strings(getInterests())
                + ",\"lookingFor\":" + Json.strings(getLookingFor()) + "}";
    }
}

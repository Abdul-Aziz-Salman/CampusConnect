package com.campusconnect.model;

import com.campusconnect.util.Json;

import java.util.List;

public class Teacher extends Person {
    private final String designation;

    /** A teacher's expertise is stored as 'skills' and research areas as 'interests'. */
    public Teacher(int id, String name, String university, String department, String designation,
                   String bio, List<String> researchAreas, List<String> expertise,
                   List<String> lookingFor) {
        super(id, name, university, department, bio, expertise, researchAreas, lookingFor);
        this.designation = designation;
    }

    @Override
    public String getRole() {
        return "teacher";
    }

    @Override
    public String toJson() {
        return "{" + commonJson()
                + ",\"designation\":" + Json.quote(designation)
                + ",\"researchAreas\":" + Json.strings(getInterests())
                + ",\"expertise\":" + Json.strings(getSkills())
                + ",\"lookingFor\":" + Json.strings(getLookingFor()) + "}";
    }
}

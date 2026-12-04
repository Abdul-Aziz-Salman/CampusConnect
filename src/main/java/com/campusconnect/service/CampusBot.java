package com.campusconnect.service;

import com.campusconnect.model.Person;
import com.campusconnect.model.Post;
import com.campusconnect.model.PostType;
import com.campusconnect.model.Student;
import com.campusconnect.model.Teacher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** CampusBot answers questions using what is on the board. */
public class CampusBot {
    private static final String LQ = "\u201C";
    private static final String RQ = "\u201D";
    private static final String DASH = "\u2014";
    private static final Pattern GREETING = Pattern.compile("^(hi|hello|hey|salam|assalamu alaikum)\\b");
    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "who", "what", "which", "is", "are", "the", "a", "an", "on", "in", "for", "with",
            "and", "or", "to", "me", "find", "show", "any", "anyone", "someone", "works", "work",
            "working", "know", "knows", "do", "does", "can", "help", "please", "i", "need", "want",
            "looking", "there", "about", "campusbot", "posts", "post", "students", "student",
            "people", "teachers", "teacher"));

    /** An item together with how well it matched the question. */
    private static class Hit<T> {
        final T item;
        final int score;

        Hit(T item, int score) {
            this.item = item;
            this.score = score;
        }
    }

    public static String reply(String question, List<Student> students, List<Teacher> teachers,
                               List<Post> posts) {
        String q = question.trim().toLowerCase();
        if (q.length() < 30 && GREETING.matcher(q).find()) {
            return "Hello! I can help you find study partners, project teammates, research "
                    + "collaborators, clubs and opportunities on CampusConnect. Try asking "
                    + LQ + "Who knows Python?" + RQ + " or " + LQ + "Which posts need design skills?" + RQ;
        }
        List<String> tokens = tokens(q);
        PostType typeHit = typeFrom(q);

        List<Hit<Person>> studentHits = new ArrayList<>();
        for (Student s : students) {
            studentHits.add(new Hit<Person>(s, score(tokens, s.searchFields())));
        }
        List<Hit<Person>> teacherHits = new ArrayList<>();
        for (Teacher t : teachers) {
            teacherHits.add(new Hit<Person>(t, score(tokens, t.searchFields())));
        }
        List<Hit<Post>> postHits = new ArrayList<>();
        for (Post p : posts) {
            List<String> fields = new ArrayList<>();
            fields.add(p.getTitle());
            fields.add(p.getCourse());
            fields.addAll(p.getSkillsNeeded());
            fields.addAll(p.getTags());
            int sc = score(tokens, fields) + (typeHit != null && p.getType() == typeHit ? 1 : 0);
            postHits.add(new Hit<Post>(p, sc));
        }
        studentHits = top(studentHits, 3);
        teacherHits = top(teacherHits, 2);
        postHits = top(postHits, 3);

        List<String> parts = new ArrayList<>();
        if (!postHits.isEmpty()) {
            List<String> items = new ArrayList<>();
            for (Hit<Post> h : postHits) {
                Post p = h.item;
                items.add(LQ + p.getTitle() + RQ + " (" + p.getType().getLabel()
                        + (p.getSkillsNeeded().isEmpty() ? "" : ", needs " + String.join(", ", p.getSkillsNeeded()))
                        + ") by " + p.getAuthor());
            }
            parts.add("On the board: " + String.join("; ", items) + ". You can join any of these from Discover.");
        }
        if (!studentHits.isEmpty()) {
            List<String> items = new ArrayList<>();
            for (Hit<Person> h : studentHits) {
                Person s = h.item;
                List<String> bits = new ArrayList<>(s.getSkills());
                bits.addAll(s.getInterests());
                if (bits.size() > 4) {
                    bits = bits.subList(0, 4);
                }
                items.add(s.getName() + (bits.isEmpty() ? "" : " (" + String.join(", ", bits) + ")"));
            }
            parts.add("People who match: " + String.join("; ", items) + ". Find them in People and tap Chat to talk.");
        }
        if (!teacherHits.isEmpty()) {
            List<String> items = new ArrayList<>();
            for (Hit<Person> h : teacherHits) {
                Person t = h.item;
                items.add(t.getName() + (t.getInterests().isEmpty()
                        ? "" : " " + DASH + " research in " + String.join(", ", t.getInterests())));
            }
            parts.add("Teachers who match: " + String.join("; ", items)
                    + ". Check their research partner calls in Discover, or message them here in Chat.");
        }
        if (!parts.isEmpty()) {
            return String.join(" ", parts);
        }
        if (posts.isEmpty() && students.isEmpty() && teachers.isEmpty()) {
            return "The board is still empty " + DASH + " no posts, students or teachers yet. Be the first: "
                    + "create a post from Discover, or add classmates from People, and I'll be able to match you right away.";
        }
        return "I couldn't find anything on the board matching that yet. Right now there are "
                + plural(posts.size(), "open post") + ", " + plural(students.size(), "student")
                + " and " + plural(teachers.size(), "teacher") + " listed. Try naming a skill or course (like "
                + LQ + "Python" + RQ + " or " + LQ + "CSE 221" + RQ + "), or create a post so others can find you.";
    }

    private static String plural(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }

    private static List<String> tokens(String q) {
        List<String> result = new ArrayList<>();
        for (String word : q.split("[^a-z0-9+#]+")) {
            if (word.length() >= 3 && !STOP_WORDS.contains(word)) {
                result.add(word);
            }
        }
        return result;
    }

    private static PostType typeFrom(String q) {
        if (q.contains("study")) {
            return PostType.STUDY;
        }
        if (q.contains("project")) {
            return PostType.PROJECT;
        }
        if (q.contains("club")) {
            return PostType.CLUB;
        }
        if (q.contains("opportunit")) {
            return PostType.OPPORTUNITY;
        }
        if (q.contains("research partner")) {
            return PostType.FACULTY;
        }
        if (q.contains("research")) {
            return PostType.RESEARCH;
        }
        return null;
    }

    /** How many of the question words appear in these fields. */
    private static int score(List<String> tokens, List<String> fields) {
        String text = String.join(" ", fields).toLowerCase();
        int score = 0;
        for (String token : tokens) {
            if (text.contains(token)) {
                score++;
            }
        }
        return score;
    }

    /** Keeps hits with a score above 0, best first, at most 'limit' of them. */
    private static <T> List<Hit<T>> top(List<Hit<T>> hits, int limit) {
        List<Hit<T>> result = new ArrayList<>();
        for (Hit<T> h : hits) {
            if (h.score > 0) {
                result.add(h);
            }
        }
        result.sort((a, b) -> b.score - a.score);
        return result.size() > limit ? new ArrayList<>(result.subList(0, limit)) : result;
    }
}

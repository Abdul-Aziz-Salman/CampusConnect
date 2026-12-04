package com.campusconnect.service;

import com.campusconnect.model.ChatMessage;
import com.campusconnect.model.Person;
import com.campusconnect.model.Post;
import com.campusconnect.model.PostType;
import com.campusconnect.model.Request;
import com.campusconnect.model.Student;
import com.campusconnect.model.Teacher;
import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Holds all the data and all the rules. The web layer only calls these methods. */
public class CampusStore {
    private int nextId = 1;
    private Person profile;
    private final List<Student> students = new ArrayList<>();
    private final List<Teacher> teachers = new ArrayList<>();
    private final List<Post> posts = new ArrayList<>();
    private final Map<Integer, Request> joins = new LinkedHashMap<>();        // postId -> request
    private final Map<Integer, Request> connections = new LinkedHashMap<>();  // studentId -> request
    private final Map<String, List<ChatMessage>> messages = new LinkedHashMap<>();
    private final List<ChatMessage> demoMessages = new ArrayList<>();

    public CampusStore() {
        loadSampleData();
    }

    // ================= Small helpers =================

    private static String text(Map<String, Object> data, String key, int max) {
        String s = Json.getString(data, key);
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static List<String> tags(Map<String, Object> data, String key) {
        return Json.getStrings(data, key, 20, 40);
    }

    private static String required(Map<String, Object> data, String key, String message) throws CampusException {
        String s = text(data, key, 100);
        if (s.isEmpty()) {
            throw new CampusException(message);
        }
        return s;
    }

    private static int parseId(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private Student findStudent(int id) throws CampusException {
        for (Student s : students) {
            if (s.getId() == id) {
                return s;
            }
        }
        throw new CampusException(404, "That student doesn't exist.");
    }

    private Teacher findTeacher(int id) throws CampusException {
        for (Teacher t : teachers) {
            if (t.getId() == id) {
                return t;
            }
        }
        throw new CampusException(404, "That teacher doesn't exist.");
    }

    private Post findPost(int id) throws CampusException {
        for (Post p : posts) {
            if (p.getId() == id) {
                return p;
            }
        }
        throw new CampusException(404, "That post doesn't exist.");
    }

    private String myName() {
        return profile != null ? profile.getName() : "You";
    }

    private List<ChatMessage> thread(String key) {
        if (!messages.containsKey(key)) {
            messages.put(key, new ArrayList<ChatMessage>());
        }
        return messages.get(key);
    }

    // ================= Profile, students, teachers =================

    public synchronized void saveProfile(Map<String, Object> data) throws CampusException {
        String name = required(data, "name", "Add your name first.");
        String university = text(data, "university", 100);
        String department = text(data, "department", 100);
        String bio = text(data, "bio", 1000);
        List<String> skills = tags(data, "skills");
        List<String> interests = tags(data, "interests");
        List<String> lookingFor = tags(data, "lookingFor");
        if (Json.getString(data, "role").equals("teacher")) {
            profile = new Teacher(0, name, university, department, "", bio, interests, skills, lookingFor);
        } else {
            profile = new Student(0, name, university, department, text(data, "year", 20),
                    bio, skills, interests, lookingFor);
        }
    }

    public synchronized void addStudent(Map<String, Object> data) throws CampusException {
        String name = required(data, "name", "Add the student's name first.");
        students.add(new Student(nextId++, name, text(data, "university", 100),
                text(data, "department", 100), text(data, "year", 20), text(data, "bio", 1000),
                tags(data, "skills"), tags(data, "interests"), tags(data, "lookingFor")));
    }

    public synchronized void addTeacher(Map<String, Object> data) throws CampusException {
        String name = required(data, "name", "Add the teacher's name first.");
        teachers.add(new Teacher(nextId++, name, text(data, "university", 100),
                text(data, "department", 100), text(data, "designation", 100), text(data, "bio", 1000),
                tags(data, "researchAreas"), tags(data, "expertise"), tags(data, "lookingFor")));
    }

    public synchronized void removeStudent(int id) throws CampusException {
        students.remove(findStudent(id));
        connections.remove(id);
        messages.remove("student-" + id);
    }

    public synchronized void removeTeacher(int id) throws CampusException {
        teachers.remove(findTeacher(id));
        messages.remove("teacher-" + id);
    }

    // ================= Posts, joins, connections =================

    public synchronized void addPost(Map<String, Object> data) throws CampusException {
        String title = required(data, "title", "Give your post a title first.");
        PostType type = PostType.fromKey(Json.getString(data, "type"));
        String role = Json.getString(data, "authorRole").equals("teacher") ? "teacher" : "student";
        if (type == PostType.FACULTY) {
            role = "teacher"; // only teachers post research partner calls
        }
        int spots = Math.max(1, Math.min(500, Json.getInt(data, "spots", 4)));
        posts.add(0, new Post(nextId++, type, role, myName(), title,
                text(data, "description", 2000), text(data, "course", 100), text(data, "meeting", 200),
                tags(data, "skillsNeeded"), tags(data, "tags"), spots, 0));
    }

    public synchronized void removePost(int id) throws CampusException {
        posts.remove(findPost(id));
        joins.remove(id);
    }

    public synchronized void join(Map<String, Object> data) throws CampusException {
        int postId = Json.getInt(data, "postId", -1);
        Post post = findPost(postId);
        if (joins.containsKey(postId)) {
            throw new CampusException("You already joined this post.");
        }
        if (post.isFull()) {
            throw new CampusException("No spots left in this post.");
        }
        joins.put(postId, new Request(text(data, "note", 500)));
    }

    public synchronized void leave(Map<String, Object> data) throws CampusException {
        int postId = Json.getInt(data, "postId", -1);
        if (joins.remove(postId) == null) {
            throw new CampusException("You haven't joined this post.");
        }
    }

    public synchronized void connect(Map<String, Object> data) throws CampusException {
        int studentId = Json.getInt(data, "studentId", -1);
        findStudent(studentId);
        if (connections.containsKey(studentId)) {
            throw new CampusException("You already sent a request to this student.");
        }
        connections.put(studentId, new Request(text(data, "note", 500)));
    }

    public synchronized void disconnect(Map<String, Object> data) throws CampusException {
        int studentId = Json.getInt(data, "studentId", -1);
        if (connections.remove(studentId) == null) {
            throw new CampusException("You haven't sent a request to this student.");
        }
    }

    // ================= Chat =================

    private void checkThread(String key) throws CampusException {
        if (key.equals("community") || key.equals("bot")) {
            return;
        }
        if (key.startsWith("student-")) {
            findStudent(parseId(key.substring("student-".length())));
        } else if (key.startsWith("teacher-")) {
            findTeacher(parseId(key.substring("teacher-".length())));
        } else {
            throw new CampusException("Unknown chat.");
        }
    }

    public synchronized void sendChat(Map<String, Object> data) throws CampusException {
        String key = Json.getString(data, "thread");
        String body = text(data, "body", 1000);
        if (body.isEmpty()) {
            throw new CampusException("Write a message first.");
        }
        checkThread(key);
        thread(key).add(new ChatMessage(myName(), body, true));
        if (key.equals("bot")) {
            thread(key).add(new ChatMessage("CampusBot", CampusBot.reply(body, students, teachers, posts), false));
        }
    }

    // ================= Student Chat (two phones on one screen) =================

    public synchronized void sendDemo(Map<String, Object> data) throws CampusException {
        Student student = findStudent(Json.getInt(data, "studentId", -1));
        String body = text(data, "body", 1000);
        if (body.isEmpty()) {
            throw new CampusException("Write a message first.");
        }
        demoMessages.add(new ChatMessage(student.getName(), body, false));
    }

    public synchronized void clearDemo() {
        demoMessages.clear();
    }

    public synchronized void loadScript(Map<String, Object> data) throws CampusException {
        Student a = findStudent(Json.getInt(data, "a", -1));
        Student b = findStudent(Json.getInt(data, "b", -1));
        if (a == b) {
            throw new CampusException("Pick two different students.");
        }
        String aFirst = a.getName().split(" ")[0];
        String bFirst = b.getName().split(" ")[0];
        demoMessages.add(new ChatMessage(a.getName(), "Hi " + bFirst + "! Are you free for a study group today?", false));
        demoMessages.add(new ChatMessage(b.getName(), "Hi " + aFirst + "! Yes, I'm free. Library at 4pm?", false));
        demoMessages.add(new ChatMessage(a.getName(),
                "Perfect! I'll bring the CSE 221 notes. We can prepare for the midterm together.", false));
        demoMessages.add(new ChatMessage(b.getName(),
                "Great, see you there! Thanks for messaging me on CampusConnect.", false));
    }

    /** Adds two students and returns their ids. */
    public synchronized int[] addPair() {
        Student a = new Student(nextId++, "Arif Hasan", "", "Computer Science", "3rd year",
                "Loves algorithms and study groups.", Arrays.asList("Python", "Algorithms"),
                Arrays.asList("Study groups", "Programming"), Arrays.asList("Study partner"));
        Student b = new Student(nextId++, "Tamanna Akter", "", "Computer Science", "3rd year",
                "Preparing for the CSE midterm.", Arrays.asList("Java", "Algorithms"),
                Arrays.asList("Study groups", "Research"), Arrays.asList("Study partner"));
        students.add(a);
        students.add(b);
        return new int[] {a.getId(), b.getId()};
    }

    // ================= Everything the page needs, as JSON =================

    public synchronized String stateJson(String extraField) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"profile\":").append(profile == null ? "null" : profile.toProfileJson());
        sb.append(",\"students\":").append(Json.objects(students));
        sb.append(",\"teachers\":").append(Json.objects(teachers));
        sb.append(",\"posts\":").append(Json.objects(posts));
        sb.append(",\"joins\":").append(requestsJson(joins, "joinedAt"));
        sb.append(",\"connections\":").append(requestsJson(connections, "connectedAt"));
        sb.append(",\"messages\":{");
        boolean first = true;
        for (Map.Entry<String, List<ChatMessage>> entry : messages.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(Json.quote(entry.getKey())).append(':').append(Json.objects(entry.getValue()));
        }
        sb.append("},\"demoMessages\":").append(Json.objects(demoMessages));
        if (extraField != null) {
            sb.append(',').append(extraField);
        }
        return sb.append('}').toString();
    }

    private static String requestsJson(Map<Integer, Request> map, String timeKey) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<Integer, Request> entry : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(entry.getKey()).append("\":").append(entry.getValue().toJson(timeKey));
        }
        return sb.append('}').toString();
    }

    // ================= Sample data so the app isn't empty =================

    private void loadSampleData() {
        String uni = "Daffodil International University";
        students.add(new Student(nextId++, "Rafi Ahmed", uni, "CSE", "3rd year",
                "Loves building things in Java and Android.",
                Arrays.asList("Java", "Android", "SQL"), Arrays.asList("Robotics", "AI"),
                Arrays.asList("Project teammates", "Study partner")));
        students.add(new Student(nextId++, "Sadia Islam", uni, "CSE", "2nd year",
                "UI designer who is learning to code.",
                Arrays.asList("Figma", "HTML", "CSS"), Arrays.asList("Web design", "Photography"),
                Arrays.asList("Developer to team up with")));
        students.add(new Student(nextId++, "Tanvir Hasan", uni, "SWE", "4th year",
                "Working on a thesis about machine learning.",
                Arrays.asList("Python", "Machine Learning"), Arrays.asList("AI", "Data science"),
                Arrays.asList("Research partner")));
        teachers.add(new Teacher(nextId++, "Dr. Farhana Karim", uni, "CSE", "Associate Professor",
                "Leads the NLP research group.",
                Arrays.asList("AI", "Natural language processing"),
                Arrays.asList("Machine Learning", "Python"),
                Arrays.asList("Research assistant", "Co-author")));

        posts.add(new Post(nextId++, PostType.STUDY, "student", "Rafi Ahmed", "OOP final exam study group",
                "Revising inheritance, interfaces and exceptions together.", "CSE 223",
                "Library, Sun & Wed 4pm", Arrays.asList("Java"), Arrays.asList("OOP"), 5, 3));
        posts.add(new Post(nextId++, PostType.PROJECT, "student", "Sadia Islam", "Campus event app team",
                "Need a developer for the backend of an event app.", "CSE 321",
                "Online, weekends", Arrays.asList("Java", "SQL"), Arrays.asList("Web design"), 3, 1));
        posts.add(new Post(nextId++, PostType.FACULTY, "teacher", "Dr. Farhana Karim",
                "Research partner for Bangla NLP",
                "Looking for two students interested in Bangla text processing.", "",
                "Faculty room, Thursdays", Arrays.asList("Python", "Machine Learning"),
                Arrays.asList("AI"), 2, 0));
        posts.add(new Post(nextId++, PostType.CLUB, "student", "Tanvir Hasan", "Robotics club recruitment",
                "Open to all departments. No experience needed.", "", "",
                new ArrayList<String>(), Arrays.asList("Robotics"), 20, 12));
        posts.add(new Post(nextId++, PostType.OPPORTUNITY, "student", "Tanvir Hasan", "Hackathon team (full)",
                "This team is already complete.", "", "", Arrays.asList("Python"),
                Arrays.asList("Hackathon"), 4, 4));
    }
}

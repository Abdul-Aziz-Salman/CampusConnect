package com.campusconnect.service;

import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** One project folder. Only its members can read or write its chat; the rule lives here, in post(). */
public class Project {
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final int MAX_STORED_MESSAGES = 500;
    private static final int MAX_SENT_MESSAGES = 200;
    private static final int MAX_MEMBERS = 200;
    private static final int MAX_MESSAGE_LENGTH = 1000;

    private static class Entry {
        final String user;
        final String body;
        final long time;

        Entry(String user, String body, long time) {
            this.user = user;
            this.body = body;
            this.time = time;
        }
    }

    private final int id;
    private String owner;
    private final String title;
    private final String description;
    private final String type;
    private final String course;
    private final String meeting;
    private final String deadline;
    private final int spots;
    private final List<String> skillsNeeded;
    private final List<String> tags;
    private final long createdAt;
    private final Set<String> members = new LinkedHashSet<>();
    private final Set<String> pendingRequests = new LinkedHashSet<>();
    private final List<Entry> messages = new ArrayList<>();

    public Project(String owner, String title, String description) {
        this(owner, title, description, "project", "", "", "", 10, new ArrayList<>(), new ArrayList<>());
    }

    public Project(String owner, String title, String description, String type, String course,
                   String meeting, int spots, List<String> skillsNeeded, List<String> tags) {
        this(owner,title,description,type,course,meeting,"",spots,skillsNeeded,tags);
    }

    public Project(String owner, String title, String description, String type, String course,
                   String meeting, String deadline, int spots, List<String> skillsNeeded, List<String> tags) {
        this(NEXT_ID.getAndIncrement(), owner, title, description, type, course, meeting, deadline, spots,
                skillsNeeded, tags, System.currentTimeMillis());
        members.add(owner);
    }

    private Project(int id, String owner, String title, String description, String type, String course,
                    String meeting, String deadline, int spots, List<String> skillsNeeded, List<String> tags, long createdAt) {
        this.id = id;
        this.owner = owner;
        this.title = title;
        this.description = description;
        this.type = type;
        this.course = course;
        this.meeting = meeting;
        this.deadline = deadline == null ? "" : deadline;
        this.spots = Math.max(1, Math.min(200, spots));
        this.skillsNeeded = new ArrayList<>(skillsNeeded);
        this.tags = new ArrayList<>(tags);
        this.createdAt = createdAt;
    }

    public String getType() { return type; }

    public int getId() {
        return id;
    }

    public String getOwner() {
        return owner;
    }

    /** Rename all references to a member when their login username changes. */
    public synchronized void renameUser(String oldName, String newName) {
        if (owner.equals(oldName)) owner = newName;
        if (members.remove(oldName)) members.add(newName);
        if (pendingRequests.remove(oldName)) pendingRequests.add(newName);
        for (int i=0;i<messages.size();i++) {
            Entry e=messages.get(i);
            if(e.user.equals(oldName)) messages.set(i,new Entry(newName,e.body,e.time));
        }
    }

    public String getTitle() {
        return title;
    }

    public boolean isOwner(String username) {
        return owner.equals(username);
    }

    public synchronized boolean isMember(String username) {
        return username != null && members.contains(username);
    }

    public synchronized void requestJoin(String username) throws CampusException {
        if (members.contains(username)) throw new CampusException("You are already a member.");
        if (pendingRequests.contains(username)) throw new CampusException("Your join request is already pending.");
        if (members.size() >= Math.min(MAX_MEMBERS, spots)) throw new CampusException("This post is full.");
        pendingRequests.add(username);
    }

    public synchronized void join(String username) throws CampusException {
        if (members.contains(username)) throw new CampusException("You are already in this project.");
        if (members.size() >= Math.min(MAX_MEMBERS, spots)) throw new CampusException("This post is full.");
        members.add(username);
    }
    public synchronized boolean hasPendingRequest(String username) { return username != null && pendingRequests.contains(username); }
    public synchronized void approveRequest(String ownerUsername, String applicant) throws CampusException {
        if (!owner.equals(ownerUsername)) throw new CampusException(403, "Only the post owner can approve requests.");
        if (!pendingRequests.remove(applicant)) throw new CampusException("That join request is no longer pending.");
        if (members.size() >= Math.min(MAX_MEMBERS, spots)) {
            pendingRequests.add(applicant);
            throw new CampusException("This post is full.");
        }
        members.add(applicant);
    }
    public synchronized void rejectRequest(String ownerUsername, String applicant) throws CampusException {
        if (!owner.equals(ownerUsername)) throw new CampusException(403, "Only the post owner can manage join requests.");
        if (!pendingRequests.remove(applicant)) throw new CampusException("That join request is no longer pending.");
    }
    public synchronized List<String> memberUsernames() { return new ArrayList<>(members); }
    public synchronized List<String> pendingUsernames() { return new ArrayList<>(pendingRequests); }

    /** Administrative removal of a user from a group, including their pending request and chat history. */
    public synchronized void removeUser(String username) {
        if (owner.equals(username)) return;
        members.remove(username);
        pendingRequests.remove(username);
        messages.removeIf(entry -> entry.user.equals(username));
    }

    /** Removes a member at the owner's request. The owner cannot remove themselves. */
    public synchronized void removeMember(String ownerUsername, String memberUsername) throws CampusException {
        if (!owner.equals(ownerUsername)) throw new CampusException(403, "Only the group owner can remove members.");
        if (owner.equals(memberUsername)) throw new CampusException("The group owner cannot be removed.");
        if (!members.remove(memberUsername)) throw new CampusException("That account is not a member of this group.");
    }

    public synchronized void leave(String username) throws CampusException {
        if (owner.equals(username)) {
            throw new CampusException("The owner can't leave. Delete the project instead.");
        }
        if (!members.remove(username)) {
            throw new CampusException("You are not in this project.");
        }
    }

    /** Adds a chat message. Refuses anyone who is not a member (403). */
    public synchronized void post(String username, String body) throws CampusException {
        if (!members.contains(username)) {
            throw new CampusException(403, "Join this project to chat.");
        }
        String text = body == null ? "" : body.trim();
        if (text.isEmpty()) {
            throw new CampusException("Write a message first.");
        }
        if (text.length() > MAX_MESSAGE_LENGTH) {
            throw new CampusException("That message is too long (max " + MAX_MESSAGE_LENGTH + " characters).");
        }
        messages.add(new Entry(username, text, System.currentTimeMillis()));
        if (messages.size() > MAX_STORED_MESSAGES) {
            messages.remove(0);
        }
    }

    public synchronized int unreadCount(String username, long since) {
        if (!isMember(username)) return 0;
        int count=0;
        for (Entry e:messages) if (!e.user.equals(username) && e.time>since) count++;
        return count;
    }

    /** The project as the page needs it. Messages are included only if 'viewer' is a member. */
    public synchronized String toJson(String viewer, Accounts accounts) {
        boolean member = isMember(viewer);
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"id\":").append(id)
                .append(",\"title\":").append(Json.quote(title))
                .append(",\"description\":").append(Json.quote(description))
                .append(",\"type\":").append(Json.quote(type))
                .append(",\"course\":").append(Json.quote(course))
                .append(",\"meeting\":").append(Json.quote(meeting))
                .append(",\"deadline\":").append(Json.quote(deadline))
                .append(",\"spots\":").append(spots)
                .append(",\"createdAt\":").append(createdAt)
                .append(",\"skillsNeeded\":").append(Json.strings(skillsNeeded))
                .append(",\"tags\":").append(Json.strings(tags))
                .append(",\"owner\":").append(Json.quote(accounts.displayName(owner))).append(",\"ownerUsername\":").append(Json.quote(owner))
                .append(",\"memberCount\":").append(members.size())
                .append(",\"isMember\":").append(member)
                .append(",\"isOwner\":").append(owner.equals(viewer))
                .append(",\"isPending\":").append(pendingRequests.contains(viewer))
                .append(",\"members\":[");
        boolean first = true;
        if (viewer != null) {
            for (String m : members) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(Json.quote(accounts.displayName(m)));
            }
        }
        sb.append("],\"memberUsernames\":").append(Json.strings(new ArrayList<>(members)));
        sb.append(",\"pendingRequests\":[");
        if (owner.equals(viewer)) {
            boolean requestFirst = true;
            for (String applicant : pendingRequests) {
                if (!requestFirst) sb.append(',');
                requestFirst = false;
                sb.append("{\"username\":").append(Json.quote(applicant))
                  .append(",\"name\":").append(Json.quote(accounts.displayName(applicant))).append('}');
            }
        }
        sb.append("],\"messages\":[");
        if (member) {
            int from = Math.max(0, messages.size() - MAX_SENT_MESSAGES);
            for (int i = from; i < messages.size(); i++) {
                Entry e = messages.get(i);
                if (i > from) {
                    sb.append(',');
                }
                sb.append("{\"name\":").append(Json.quote(accounts.displayName(e.user)))
                        .append(",\"body\":").append(Json.quote(e.body))
                        .append(",\"time\":").append(e.time)
                        .append(",\"mine\":").append(e.user.equals(viewer)).append('}');
            }
        }
        return sb.append("]}").toString();
    }

    // ================= Saving and loading =================

    public synchronized String toStorageJson() {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"id\":").append(id)
                .append(",\"owner\":").append(Json.quote(owner))
                .append(",\"title\":").append(Json.quote(title))
                .append(",\"description\":").append(Json.quote(description))
                .append(",\"type\":").append(Json.quote(type))
                .append(",\"course\":").append(Json.quote(course))
                .append(",\"meeting\":").append(Json.quote(meeting))
                .append(",\"deadline\":").append(Json.quote(deadline))
                .append(",\"spots\":").append(spots)
                .append(",\"skillsNeeded\":").append(Json.strings(skillsNeeded))
                .append(",\"tags\":").append(Json.strings(tags))
                .append(",\"createdAt\":").append(createdAt)
                .append(",\"members\":").append(Json.strings(new ArrayList<>(members)))
                .append(",\"pendingRequests\":").append(Json.strings(new ArrayList<>(pendingRequests)))
                .append(",\"messages\":[");
        for (int i = 0; i < messages.size(); i++) {
            Entry e = messages.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"user\":").append(Json.quote(e.user))
                    .append(",\"body\":").append(Json.quote(e.body))
                    .append(",\"time\":").append(e.time).append('}');
        }
        return sb.append("]}").toString();
    }

    private static String safeType(String type) {
        return java.util.Arrays.asList("study", "project", "research", "club", "opportunity", "faculty").contains(type)
                ? type : "project";
    }

    @SuppressWarnings("unchecked")
    public static Project fromMap(Map<String, Object> m) {
        int id = Json.getInt(m, "id", 0);
        if (id <= 0) {
            id = NEXT_ID.getAndIncrement();
        } else {
            final int next = id + 1;
            NEXT_ID.accumulateAndGet(next, Math::max);
        }
        String owner = Json.getString(m, "owner");
        Project p = new Project(id, owner, Json.getString(m, "title"), Json.getString(m, "description"),
                safeType(Json.getString(m, "type")), Json.getString(m, "course"), Json.getString(m, "meeting"), Json.getString(m, "deadline"),
                Json.getInt(m, "spots", 10), Json.getStrings(m, "skillsNeeded", 30, 50),
                Json.getStrings(m, "tags", 30, 50), Json.getLong(m, "createdAt", System.currentTimeMillis()));
        p.members.add(owner);
        p.members.addAll(Json.getStrings(m, "members", MAX_MEMBERS, 40));
        p.pendingRequests.addAll(Json.getStrings(m, "pendingRequests", MAX_MEMBERS, 40));
        Object raw = m.get("messages");
        if (raw instanceof List) {
            for (Object item : (List<Object>) raw) {
                if (item instanceof Map) {
                    Map<String, Object> e = (Map<String, Object>) item;
                    String user = Json.getString(e, "user");
                    String body = Json.getString(e, "body");
                    if (!user.isEmpty() && !body.isEmpty() && p.messages.size() < MAX_STORED_MESSAGES) {
                        p.messages.add(new Entry(user, body, Json.getLong(e, "time", 0)));
                    }
                }
            }
        }
        return p;
    }
}

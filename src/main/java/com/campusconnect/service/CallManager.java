package com.campusconnect.service;

import com.campusconnect.util.CampusException;
import com.campusconnect.util.Json;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ephemeral WebRTC signaling for one-to-one calls.
 * Media never passes through CampusConnect; only SDP and ICE metadata do.
 * Call state is intentionally transient and is removed after a short retention window.
 */
public final class CallManager {
    private static final long RING_TIMEOUT = 45_000L;
    private static final long MAX_CALL_AGE = 2L * 60 * 60 * 1000;
    private static final int MAX_SIGNAL_BYTES = 24_000;
    private final Map<String, Call> calls = new ConcurrentHashMap<>();

    private static final class Signal {
        final long seq;
        final String to, type, payload;
        Signal(long seq, String to, String type, String payload) {
            this.seq=seq; this.to=to; this.type=type; this.payload=payload;
        }
        String json() {
            return "{\"seq\":"+seq+",\"type\":"+Json.quote(type)+",\"payload\":"+payload+"}";
        }
    }
    private static final class Call {
        final String id, from, to, mode;
        final long createdAt;
        long updatedAt, seq;
        String status="ringing";
        final List<Signal> signals=new ArrayList<>();
        Call(String id,String from,String to,String mode,long now) {
            this.id=id;this.from=from;this.to=to;this.mode=mode;this.createdAt=now;this.updatedAt=now;
        }
        boolean involves(String user) { return from.equals(user)||to.equals(user); }
        String other(String user) { return from.equals(user)?to:from; }
        String json() {
            return "{\"callId\":"+Json.quote(id)+",\"from\":"+Json.quote(from)+",\"to\":"+Json.quote(to)
                +",\"mode\":"+Json.quote(mode)+",\"status\":"+Json.quote(status)+",\"createdAt\":"+createdAt+"}";
        }
    }

    public synchronized String route(String method,String path,Map<String,Object> data,String me,
            Accounts accounts,Map<String,Set<String>> connections) throws CampusException {
        if(me==null) throw new CampusException(401,"Log in to use calling.");
        cleanup();
        if(method.equals("GET") && path.equals("/api/calls/current")) {
            StringBuilder out=new StringBuilder("{\"calls\":["); boolean first=true;
            for(Call c:calls.values()) if(c.involves(me) && (c.status.equals("ringing")||c.status.equals("active"))) {
                if(!first)out.append(','); first=false; out.append(c.json());
            }
            return out.append("]}").toString();
        }
        if(!method.equals("POST")) throw new CampusException(404,"Call endpoint not found.");
        if(path.equals("/api/calls/start")) {
            String to=Json.getString(data,"to").toLowerCase(Locale.ROOT);
            String mode=Json.getString(data,"mode");
            if(!mode.equals("audio")&&!mode.equals("video")) throw new CampusException("Choose an audio or video call.");
            if(to.isEmpty()||to.equals(me)||!accounts.exists(to)) throw new CampusException("Choose a valid CampusConnect member.");
            Set<String> mine=connections.get(me), theirs=connections.get(to);
            if(mine==null||theirs==null||!mine.contains(to)||!theirs.contains(me))
                throw new CampusException(403,"You can call only a connected member.");
            for(Call c:calls.values()) if((c.status.equals("ringing")||c.status.equals("active"))&&(c.involves(me)||c.involves(to)))
                throw new CampusException(409,"One of you is already in another call.");
            Call c=new Call(UUID.randomUUID().toString(),me,to,mode,System.currentTimeMillis());
            calls.put(c.id,c);
            return "{\"call\":"+c.json()+"}";
        }
        String id=Json.getString(data,"callId");
        Call c=calls.get(id);
        if(c==null) throw new CampusException(404,"This call is no longer available.");
        if(!c.involves(me)) throw new CampusException(403,"You are not part of this call.");
        long now=System.currentTimeMillis();
        if(path.equals("/api/calls/accept")) {
            if(!c.to.equals(me)||!c.status.equals("ringing")) throw new CampusException(409,"This call cannot be accepted.");
            c.status="active";c.updatedAt=now;
            return "{\"call\":"+c.json()+"}";
        }
        if(path.equals("/api/calls/decline")||path.equals("/api/calls/end")) {
            if(!c.status.equals("ringing")&&!c.status.equals("active")) return "{\"call\":"+c.json()+"}";
            c.status=path.endsWith("/decline")?"declined":"ended";c.updatedAt=now;
            return "{\"call\":"+c.json()+"}";
        }
        if(path.equals("/api/calls/signal")) {
            if(!c.status.equals("active")&&!c.status.equals("ringing")) throw new CampusException(409,"This call has already ended.");
            String type=Json.getString(data,"type");
            if(!type.equals("offer")&&!type.equals("answer")&&!type.equals("ice")) throw new CampusException("Invalid call signal.");
            if(type.equals("offer")&&!c.from.equals(me)) throw new CampusException(403,"Only the caller can send the offer.");
            if(type.equals("answer")&&!c.to.equals(me)) throw new CampusException(403,"Only the recipient can send the answer.");
            Object payload=data.get("payload");
            if(!(payload instanceof Map)) throw new CampusException("Invalid call signal payload.");
            String json=jsonValue(payload);
            if(json.length()>MAX_SIGNAL_BYTES) throw new CampusException(413,"Call signal is too large.");
            c.signals.add(new Signal(++c.seq,c.other(me),type,json)); c.updatedAt=now;
            if(c.signals.size()>240) c.signals.remove(0);
            return "{\"ok\":true,\"seq\":"+c.seq+"}";
        }
        if(path.equals("/api/calls/poll")) {
            long after=Json.getLong(data,"after",0);
            StringBuilder out=new StringBuilder("{\"status\":"+Json.quote(c.status)+",\"seq\":"+c.seq+",\"events\":[");
            boolean first=true;
            for(Signal e:c.signals) if(e.to.equals(me)&&e.seq>after) {
                if(!first)out.append(',');first=false;out.append(e.json());
            }
            return out.append("]}").toString();
        }
        throw new CampusException(404,"Call endpoint not found.");
    }

    private void cleanup() {
        long now=System.currentTimeMillis();
        Iterator<Call> it=calls.values().iterator();
        while(it.hasNext()) {
            Call c=it.next();
            if(c.status.equals("ringing")&&now-c.createdAt>RING_TIMEOUT) c.status="missed";
            if(now-c.createdAt>MAX_CALL_AGE || (c.status.equals("ended")||c.status.equals("declined")||c.status.equals("missed"))&&now-c.updatedAt>120_000L)
                it.remove();
        }
    }

    private static String jsonValue(Object value) {
        if(value==null)return "null";
        if(value instanceof String)return Json.quote((String)value);
        if(value instanceof Number||value instanceof Boolean)return String.valueOf(value);
        if(value instanceof Map) {
            StringBuilder b=new StringBuilder("{");boolean first=true;
            for(Map.Entry<?,?> e:((Map<?,?>)value).entrySet()) {
                if(!(e.getKey() instanceof String))continue;
                if(!first)b.append(',');first=false;
                b.append(Json.quote((String)e.getKey())).append(':').append(jsonValue(e.getValue()));
            }
            return b.append('}').toString();
        }
        if(value instanceof List) {
            StringBuilder b=new StringBuilder("[");boolean first=true;
            for(Object item:(List<?>)value){if(!first)b.append(',');first=false;b.append(jsonValue(item));}
            return b.append(']').toString();
        }
        return "null";
    }
}

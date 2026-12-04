package com.campusconnect.util;

/** Our own exception. It carries an HTTP status so the server can send a clear error. */
public class CampusException extends Exception {
    private static final long serialVersionUID = 1L;
    private final int status;

    public CampusException(String message) {
        this(400, message);
    }

    public CampusException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}

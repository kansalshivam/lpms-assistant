package org.egov.assistant.lnp;

/** LnP couldn't or wouldn't answer. The message is safe to show: it never holds a token or an LnP response. */
public class LnpException extends RuntimeException {

    public enum Kind {
        /** The admin's login has ended. */
        NOT_CONNECTED,
        /** LnP doesn't allow this for this login. */
        NOT_ALLOWED,
        NOT_FOUND,
        /** LnP is down, slow or answered with an error. */
        UNAVAILABLE
    }

    private final Kind kind;

    public LnpException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}

package com.strata.body;

/**
 * The structured outcome of one deliberate action (dig, attack, use, select).
 *
 * <p>Refusals keep their cause instead of collapsing to a boolean: a permission denial
 * is the task's answer, a consent request is something the owner has to settle, and a
 * server refusal is the world saying no. Tasks turn each into their own result.
 */
public record BodyAction(Status status, String detail) {

    public enum Status {
        /** The action happened (or the swing/dig is progressing). */
        DONE,
        /** Pressed but still in progress: keep ticking. */
        PROGRESS,
        /** There was nothing under the crosshair. */
        MISSED,
        /** The permission layer said no. */
        DENIED,
        /** The permission layer wants the owner's consent first. */
        NEEDS_CONSENT,
        /** The server refused (protection, adventure mode, another mod). */
        SERVER_REFUSED
    }

    public static BodyAction done(String detail) {
        return new BodyAction(Status.DONE, detail);
    }

    public static BodyAction progress(String detail) {
        return new BodyAction(Status.PROGRESS, detail);
    }

    public static BodyAction missed(String detail) {
        return new BodyAction(Status.MISSED, detail);
    }

    public static BodyAction denied(String detail) {
        return new BodyAction(Status.DENIED, detail);
    }

    public static BodyAction needsConsent(String detail) {
        return new BodyAction(Status.NEEDS_CONSENT, detail);
    }

    public static BodyAction serverRefused(String detail) {
        return new BodyAction(Status.SERVER_REFUSED, detail);
    }

    public boolean refused() {
        return status == Status.DENIED || status == Status.NEEDS_CONSENT || status == Status.SERVER_REFUSED;
    }
}

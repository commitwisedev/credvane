package dev.credvane.common;

import io.micronaut.http.HttpStatus;

/** A failure that maps directly to an HTTP status and a message safe to show the caller. */
public class CredvaneException extends RuntimeException {

    private final HttpStatus status;

    public CredvaneException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    public static CredvaneException notFound(String what) {
        return new CredvaneException(HttpStatus.NOT_FOUND, what + " not found");
    }

    public static CredvaneException unauthorized(String message) {
        return new CredvaneException(HttpStatus.UNAUTHORIZED, message);
    }

    public static CredvaneException forbidden(String message) {
        return new CredvaneException(HttpStatus.FORBIDDEN, message);
    }

    public static CredvaneException invalid(String message) {
        return new CredvaneException(HttpStatus.BAD_REQUEST, message);
    }

    public static CredvaneException unavailable(String message) {
        return new CredvaneException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }

    public static CredvaneException conflict(String message) {
        return new CredvaneException(HttpStatus.CONFLICT, message);
    }
}

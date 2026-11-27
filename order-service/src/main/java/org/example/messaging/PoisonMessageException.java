package org.example.messaging;

/** A message that can never be processed (for example malformed JSON). Retrying cannot fix it. */
public class PoisonMessageException extends RuntimeException {

    public PoisonMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}


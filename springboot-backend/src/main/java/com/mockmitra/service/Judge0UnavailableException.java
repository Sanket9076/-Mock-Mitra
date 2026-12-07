package com.mockmitra.service;

public class Judge0UnavailableException extends RuntimeException {
    public Judge0UnavailableException(String message) {
        super(message);
    }

    public Judge0UnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

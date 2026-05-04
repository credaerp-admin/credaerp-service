package com.saitech.pos.exception;

public class GstReportingException extends RuntimeException {
    public GstReportingException(String message) {
        super(message);
    }

    public GstReportingException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.saitech.pos.service;

public class ValidationIssue {
    public enum Severity { ERROR, WARNING }

    private final Severity severity;
    private final String message;
    private final String referenceId;
    private final String context;

    public ValidationIssue(Severity severity, String message, String referenceId, String context) {
        this.severity = severity;
        this.message = message;
        this.referenceId = referenceId;
        this.context = context;
    }

    public Severity getSeverity() { return severity; }
    public String getMessage() { return message; }
    public String getReferenceId() { return referenceId; }
    public String getContext() { return context; }

    @Override
    public String toString() {
        return String.format("[%s] %s (Ref: %s, Context: %s)", severity, message, referenceId, context);
    }
}

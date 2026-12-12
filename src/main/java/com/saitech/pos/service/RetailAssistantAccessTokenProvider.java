package com.saitech.pos.service;

/** Supplies a short-lived Firebase Auth ID token; never an Admin SDK credential. */
@FunctionalInterface
public interface RetailAssistantAccessTokenProvider {
    String getIdToken() throws RetailAssistantCloudException;
}

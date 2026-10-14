package com.saitech.pos.service;

import java.nio.file.Path;
import java.util.List;

public interface EmailTransport {
    void send(String messageId, String recipient, String subject, String body, List<Path> attachments) throws Exception;
}

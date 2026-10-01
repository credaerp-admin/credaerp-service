package com.saitech.pos.event;

import org.java_websocket.WebSocket;

/** Published when a connected phone requests a full product catalog sync to cache locally. */
public record CatalogSyncRequestEvent(WebSocket requesterConn) {}

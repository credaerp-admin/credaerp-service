package com.saitech.pos.event;

import org.java_websocket.WebSocket;

public record StockQueryEvent(
        String barcode,
        WebSocket requesterConn
) {}

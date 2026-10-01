package com.saitech.pos.util;

import javafx.application.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * A lightweight, in-memory event bus designed for offline desktop usage.
 * Decouples DAOs from UI controllers to prevent polling the database.
 */
public class EventBus {
    private static final Logger logger = LoggerFactory.getLogger(EventBus.class);
    
    // Map of Event Class Type to a list of subscribers for that type
    private static final Map<Class<?>, List<Consumer<Object>>> listeners = new ConcurrentHashMap<>();

    /**
     * Subscribe to a specific event type.
     */
    @SuppressWarnings("unchecked")
    public static <T> void subscribe(Class<T> eventType, Consumer<T> listener) {
        listeners.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                 .add((Consumer<Object>) listener);
        logger.debug("Subscribed to event: {}", eventType.getSimpleName());
    }

    /**
     * Unsubscribe a specific listener.
     */
    public static <T> void unsubscribe(Class<T> eventType, Consumer<T> listener) {
        List<Consumer<Object>> subs = listeners.get(eventType);
        if (subs != null) {
            subs.remove(listener);
        }
    }

    /**
     * Clears all subscribers for a specific event type.
     * Useful for preventing duplicate subscriptions when controllers are re-initialized.
     */
    public static void clear(Class<?> eventType) {
        listeners.remove(eventType);
    }

    /**
     * Publish an event to all subscribers.
     * The listener execution occurs on the JavaFX Application Thread
     * so that UI elements can be updated safely.
     */
    public static void publish(Object event) {
        if (event == null) return;
        
        Class<?> eventType = event.getClass();
        List<Consumer<Object>> subs = listeners.get(eventType);
        
        if (subs != null && !subs.isEmpty()) {
            logger.debug("Publishing event: {}", eventType.getSimpleName());
            Platform.runLater(() -> {
                for (Consumer<Object> listener : subs) {
                    try {
                        listener.accept(event);
                    } catch (Exception e) {
                        logger.error("Error executing event listener for {}", eventType.getSimpleName(), e);
                    }
                }
            });
        }
    }
}

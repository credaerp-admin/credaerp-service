package com.saitech.pos.event;

import com.saitech.pos.model.Item;

/**
 * Event fired when an item is successfully created or updated in the database.
 */
public class ItemUpdatedEvent {
    private final Item item;

    public ItemUpdatedEvent(Item item) {
        this.item = item;
    }

    public Item getItem() {
        return item;
    }
}

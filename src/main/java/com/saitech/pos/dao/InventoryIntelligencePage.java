package com.saitech.pos.dao;

import java.util.List;
import java.util.Map;

public record InventoryIntelligencePage(List<Map<String, Object>> items, int totalCount) {
}

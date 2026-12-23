package dev.coolbot.bot.managers.workflow.data;

import java.util.*;

/**
 * Lazy-loading map for roster access in Liquid templates.
 * Fetches rosters from the database on-demand when accessed via roster[roster_id].
 */
public class LazyRosterMap implements Map<String, Object> {
    private final String guildId;
    private final WorkflowDataAccessService dataService;
    private final Map<String, Object> cache = new HashMap<>();
    
    public LazyRosterMap(String guildId, WorkflowDataAccessService dataService) {
        this.guildId = guildId;
        this.dataService = dataService;
    }
    
    @Override
    public Object get(Object key) {
        if (key == null) {
            return null;
        }
        
        String rosterId = key.toString();
        
        // Check cache first
        if (cache.containsKey(rosterId)) {
            return cache.get(rosterId);
        }
        
        // Lazy-load roster from database
        Map<String, Object> rosterData = dataService.buildRosterContext(guildId, rosterId);
        
        // Cache it (even if empty/error, to avoid repeated DB calls)
        cache.put(rosterId, rosterData);
        
        return rosterData;
    }
    
    @Override
    public int size() {
        return cache.size();
    }
    
    @Override
    public boolean isEmpty() {
        return cache.isEmpty();
    }
    
    @Override
    public boolean containsKey(Object key) {
        // Try to get it - this will lazy-load if not cached
        return get(key) != null;
    }
    
    @Override
    public boolean containsValue(Object value) {
        return cache.containsValue(value);
    }
    
    @Override
    public Object put(String key, Object value) {
        return cache.put(key, value);
    }
    
    @Override
    public Object remove(Object key) {
        return cache.remove(key);
    }
    
    @Override
    public void putAll(Map<? extends String, ?> m) {
        cache.putAll(m);
    }
    
    @Override
    public void clear() {
        cache.clear();
    }
    
    @Override
    public Set<String> keySet() {
        return cache.keySet();
    }
    
    @Override
    public Collection<Object> values() {
        return cache.values();
    }
    
    @Override
    public Set<Entry<String, Object>> entrySet() {
        return cache.entrySet();
    }
}


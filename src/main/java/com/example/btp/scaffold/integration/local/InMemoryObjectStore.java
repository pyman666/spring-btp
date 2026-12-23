package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.storage.ObjectStore;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryObjectStore implements ObjectStore {

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    @Override
    public void put(String key, byte[] content, String contentType) {
        entries.put(key, new Entry(Arrays.copyOf(content, content.length), contentType));
    }

    @Override
    public Optional<byte[]> get(String key) {
        return Optional.ofNullable(entries.get(key)).map(entry -> Arrays.copyOf(entry.content(), entry.content().length));
    }

    @Override
    public void delete(String key) {
        entries.remove(key);
    }

    @Override
    public boolean exists(String key) {
        return entries.containsKey(key);
    }

    public int size() {
        return entries.size();
    }

    private record Entry(byte[] content, String contentType) {
    }
}

package com.example.btp.scaffold.integration.storage;

import java.util.Optional;

public interface ObjectStore {

    void put(String key, byte[] content, String contentType);

    Optional<byte[]> get(String key);

    void delete(String key);

    boolean exists(String key);
}

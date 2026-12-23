package com.example.btp.scaffold.common.jpa;

import java.io.Serializable;

/**
 * Serializable lambda shape used to resolve entity field names for type-safe queries.
 */
@FunctionalInterface
public interface SFunction<T, R> extends Serializable {
    R apply(T source);
}

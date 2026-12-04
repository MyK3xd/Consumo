package com.consumo.repository;

import com.consumo.model.Consumer;
import com.consumo.model.ConsumerStatus;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository contract for household {@link Consumer} entities.
 * Designed so the underlying persistence can migrate from CSV to SQLite without
 * changing service or UI code.
 *
 * <p>Implementations must never delete consumer records; archiving is represented
 * via {@link ConsumerStatus#ARCHIVED}.</p>
 */
public interface ConsumerRepository {

    List<Consumer> findAll();

    Optional<Consumer> findById(String consumerId);

    List<Consumer> findByStatus(ConsumerStatus status);

    boolean existsById(String consumerId);

    /**
     * Generates the next unique consumer ID (e.g., C001, C002, ...).
     * Generated IDs must never reuse previously issued or archived IDs.
     */
    String nextId();

    /**
     * Inserts a new consumer or updates an existing consumer with the same ID.
     */
    Consumer save(Consumer consumer);
}

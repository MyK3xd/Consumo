package com.consumo.repository;

import com.consumo.model.UtilityAssignment;
import com.consumo.model.UtilityType;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository contract for {@link UtilityAssignment} entities.
 *
 * <p>Implementations must preserve inactive assignments as historical records
 * and must never delete assignment rows or reuse assignment IDs.</p>
 */
public interface UtilityAssignmentRepository {

    List<UtilityAssignment> findAll();

    Optional<UtilityAssignment> findById(String assignmentId);

    List<UtilityAssignment> findByConsumerId(String consumerId);

    List<UtilityAssignment> findActiveByConsumerId(String consumerId);

    Optional<UtilityAssignment> findActiveByConsumerAndType(String consumerId, UtilityType utilityType);

    boolean existsById(String assignmentId);

    /**
     * Generates the next unique assignment ID (e.g., U001, U002, ...).
     * Generated IDs must never reuse previously issued or inactive IDs.
     */
    String nextId();

    /**
     * Inserts a new utility assignment or updates an existing assignment with the same ID.
     */
    UtilityAssignment save(UtilityAssignment assignment);
}

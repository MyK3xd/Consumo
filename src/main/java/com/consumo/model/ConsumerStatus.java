package com.consumo.model;

/**
 * Lifecycle status of a household consumer record.
 * Archived consumers remain stored for historical reference and are never deleted.
 */
public enum ConsumerStatus {
    ACTIVE,
    ARCHIVED
}

package com.stride.shared.model;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

/**
 * Adds a status and an optional reason to {@link BaseEntity}. Only tables that have both columns
 * extend it; each entity names the enum of statuses it allows, stored by name.
 *
 * <p>{@code status} has no default here: a missing status must fail, not become active.</p>
 *
 * @param <S> the entity's status enum
 */
@Getter
@Setter
@MappedSuperclass
public abstract class StatusEntity<S extends Enum<S>> extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private S status;

    @Column(name = "status_description")
    private String statusDescription;
}

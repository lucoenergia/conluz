package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A record of a supply status change. It is {@link Immutable}, so Hibernate never writes an update for it: a record is
 * inserted once, and the correction of its effective date (SUP-015) is the only update, written by an explicit
 * statement. The references to the supply and the user are plain identifiers, so the entity has no association that
 * could cascade, and the database sets the user to null when that account is deleted.
 */
@Immutable
@Entity(name = "supply_status_changes")
public class SupplyStatusChangeEntity {

    @Id
    private UUID id;

    @Column(name = "supply_id", nullable = false)
    private UUID supplyId;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "changed_by")
    private UUID changedBy;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    @Column(name = "changed_by_full_name")
    private String changedByFullName;

    @Column(name = "changed_by_personal_id")
    private String changedByPersonalId;

    // Assigned by the database on insert
    @Column(name = "recorded_sequence", insertable = false, updatable = false)
    private Long recordedSequence;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getSupplyId() {
        return supplyId;
    }

    public void setSupplyId(UUID supplyId) {
        this.supplyId = supplyId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public void setEffectiveDate(LocalDate effectiveDate) {
        this.effectiveDate = effectiveDate;
    }

    public UUID getChangedBy() {
        return changedBy;
    }

    public void setChangedBy(UUID changedBy) {
        this.changedBy = changedBy;
    }

    public Instant getChangedAt() {
        return changedAt;
    }

    public void setChangedAt(Instant changedAt) {
        this.changedAt = changedAt;
    }

    public Long getRecordedSequence() {
        return recordedSequence;
    }

    public String getChangedByFullName() {
        return changedByFullName;
    }

    public void setChangedByFullName(String changedByFullName) {
        this.changedByFullName = changedByFullName;
    }

    public String getChangedByPersonalId() {
        return changedByPersonalId;
    }

    public void setChangedByPersonalId(String changedByPersonalId) {
        this.changedByPersonalId = changedByPersonalId;
    }

}

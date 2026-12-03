package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A record of a correction of the effective date of a supply status change. It is {@link Immutable}, so Hibernate
 * never writes an update for it: a record is inserted once and then only read (SUP-015). The references to the change
 * and the user are plain identifiers, so the entity has no association that could cascade, and the database sets the
 * user to null when that account is deleted.
 */
@Immutable
@Entity(name = "supply_status_change_corrections")
public class SupplyStatusChangeCorrectionEntity {

    @Id
    private UUID id;

    @Column(name = "status_change_id", nullable = false)
    private UUID statusChangeId;

    @Column(name = "previous_effective_date", nullable = false)
    private LocalDate previousEffectiveDate;

    @Column(name = "new_effective_date", nullable = false)
    private LocalDate newEffectiveDate;

    @Column(name = "corrected_by")
    private UUID correctedBy;

    @Column(name = "corrected_at", nullable = false)
    private Instant correctedAt;

    @Column(name = "corrected_by_full_name")
    private String correctedByFullName;

    @Column(name = "corrected_by_personal_id")
    private String correctedByPersonalId;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getStatusChangeId() {
        return statusChangeId;
    }

    public void setStatusChangeId(UUID statusChangeId) {
        this.statusChangeId = statusChangeId;
    }

    public LocalDate getPreviousEffectiveDate() {
        return previousEffectiveDate;
    }

    public void setPreviousEffectiveDate(LocalDate previousEffectiveDate) {
        this.previousEffectiveDate = previousEffectiveDate;
    }

    public LocalDate getNewEffectiveDate() {
        return newEffectiveDate;
    }

    public void setNewEffectiveDate(LocalDate newEffectiveDate) {
        this.newEffectiveDate = newEffectiveDate;
    }

    public UUID getCorrectedBy() {
        return correctedBy;
    }

    public void setCorrectedBy(UUID correctedBy) {
        this.correctedBy = correctedBy;
    }

    public Instant getCorrectedAt() {
        return correctedAt;
    }

    public void setCorrectedAt(Instant correctedAt) {
        this.correctedAt = correctedAt;
    }

    public String getCorrectedByFullName() {
        return correctedByFullName;
    }

    public void setCorrectedByFullName(String correctedByFullName) {
        this.correctedByFullName = correctedByFullName;
    }

    public String getCorrectedByPersonalId() {
        return correctedByPersonalId;
    }

    public void setCorrectedByPersonalId(String correctedByPersonalId) {
        this.correctedByPersonalId = correctedByPersonalId;
    }

}

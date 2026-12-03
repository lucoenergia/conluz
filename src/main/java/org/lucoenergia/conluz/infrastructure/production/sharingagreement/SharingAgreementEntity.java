package org.lucoenergia.conluz.infrastructure.production.sharingagreement;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.infrastructure.production.plant.PlantEntity;

/**
 * No domain object, mapper, service or controller exists for this entity yet -- those arrive in
 * phase 5, once there is a real consumer. The {@code @Schema(description = ...)} comment location
 * required elsewhere in this codebase for user-facing fields cannot be completed until then.
 */
@Entity(name = "sharing_agreement")
public class SharingAgreementEntity {

    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plant_id")
    private PlantEntity plant;
    private String name;
    private String notes;
    @Enumerated(EnumType.STRING)
    private SharingAgreementStatus status;
    @Column(name = "nominal_power_kw")
    private BigDecimal nominalPowerKW;
    @Column(name = "created_at")
    private Instant createdAt;
    /**
     * NULL means the agreement was created by the system (a migration), not by a person. See the
     * {@code created_by} column remarks in {@code create_table_sharing_agreement.xml} for why no
     * synthetic "system" user is used instead.
     */
    @Column(name = "created_by")
    private UUID createdBy;
    /**
     * NULL means the agreement has never been edited since creation.
     */
    @Column(name = "updated_at")
    private Instant updatedAt;
    /**
     * NULL means the agreement has never been edited since creation.
     */
    @Column(name = "updated_by")
    private UUID updatedBy;
    /**
     * NULL means no sent date is recorded for the agreement's distributor file.
     */
    @Column(name = "distributor_file_sent_on")
    private LocalDate distributorFileSentOn;
    /**
     * The copy of who created the agreement (ACC-023), written with {@code created_by} and never updated. NULL when
     * the agreement was created by the system.
     */
    @Column(name = "created_by_full_name", updatable = false)
    private String createdByFullName;
    @Column(name = "created_by_personal_id", updatable = false)
    private String createdByPersonalId;
    /**
     * The copy of who last edited the agreement (ACC-023), written with {@code updated_by} by each edit.
     */
    @Column(name = "updated_by_full_name")
    private String updatedByFullName;
    @Column(name = "updated_by_personal_id")
    private String updatedByPersonalId;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public PlantEntity getPlant() {
        return plant;
    }

    public void setPlant(PlantEntity plant) {
        this.plant = plant;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public SharingAgreementStatus getStatus() {
        return status;
    }

    public void setStatus(SharingAgreementStatus status) {
        this.status = status;
    }

    public BigDecimal getNominalPowerKW() {
        return nominalPowerKW;
    }

    public void setNominalPowerKW(BigDecimal nominalPowerKW) {
        this.nominalPowerKW = nominalPowerKW;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(UUID createdBy) {
        this.createdBy = createdBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(UUID updatedBy) {
        this.updatedBy = updatedBy;
    }

    public LocalDate getDistributorFileSentOn() {
        return distributorFileSentOn;
    }

    public void setDistributorFileSentOn(LocalDate distributorFileSentOn) {
        this.distributorFileSentOn = distributorFileSentOn;
    }

    public String getCreatedByFullName() {
        return createdByFullName;
    }

    public void setCreatedByFullName(String createdByFullName) {
        this.createdByFullName = createdByFullName;
    }

    public String getCreatedByPersonalId() {
        return createdByPersonalId;
    }

    public void setCreatedByPersonalId(String createdByPersonalId) {
        this.createdByPersonalId = createdByPersonalId;
    }


    public String getUpdatedByFullName() {
        return updatedByFullName;
    }

    public void setUpdatedByFullName(String updatedByFullName) {
        this.updatedByFullName = updatedByFullName;
    }

    public String getUpdatedByPersonalId() {
        return updatedByPersonalId;
    }

    public void setUpdatedByPersonalId(String updatedByPersonalId) {
        this.updatedByPersonalId = updatedByPersonalId;
    }

}

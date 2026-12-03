package org.lucoenergia.conluz.infrastructure.production.sharingagreement;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.SharingAgreementCapabilitiesResponse;

@Schema(requiredProperties = {"id", "plantId", "name", "notes", "status", "nominalPowerKW", "createdAt", "createdBy", "updatedAt", "updatedBy", "distributorFileSentOn", "file", "capabilities"})
public class SharingAgreementResponse {

    @Schema(description = "Internal unique identifier of the sharing agreement", example = "ebbe60d1-f9db-455c-8c2d-c34ae7a1c23c")
    private final UUID id;
    @Schema(description = "Identifier of the plant this agreement distributes production from", example = "4b2f60d1-f9db-455c-8c2d-c34ae7a1c23c")
    private final UUID plantId;
    @Schema(description = "Human-readable label for the agreement", example = "Reparto 2025-2026")
    private final String name;
    @Schema(description = "Free-text notes about the agreement", example = "Adjusted after member B joined", types = {"string", "null"})
    private final String notes;
    @Schema(description = "Status of the agreement: DRAFT, PUBLISHED or SUPERSEDED", example = "PUBLISHED")
    private final SharingAgreementStatus status;
    @Schema(description = "Snapshot of the plant's nominal power at authoring time, in kW.", example = "12.5")
    private final BigDecimal nominalPowerKW;
    @Schema(description = "Date and time the agreement was created")
    private final Instant createdAt;
    @Schema(description = "Identifier of the user who created the agreement. Null means it was created by the system (a migration), not by a person, or that the creator's account has been deleted", types = {"string", "null"})
    private final UUID createdBy;
    @Schema(description = "Date and time the agreement was last edited. Null means it has never been edited since creation", types = {"string", "null"})
    private final Instant updatedAt;
    @Schema(description = "Identifier of the user who last edited the agreement. Null means it has never been edited since creation, or that the last editor's account has been deleted", types = {"string", "null"})
    private final UUID updatedBy;
    @Schema(description = "Day the agreement's distributor file was sent to the distributor (local date). Optional. Lower bound from which the distributor is expected to apply the coefficients.", types = {"string", "null"})
    private final LocalDate distributorFileSentOn;
    @Schema(description = "Metadata of the latest evidence file uploaded for this agreement. Null means no file has been uploaded, never that it wasn't loaded", types = {"object", "null"})
    private final SharingAgreementFileResponse file;

    @Schema(description = "What the caller may do with this sharing agreement.")
    private final SharingAgreementCapabilitiesResponse capabilities;

    public SharingAgreementResponse(SharingAgreement sharingAgreement,
                                    SharingAgreementCapabilitiesResponse capabilities) {
        this.id = sharingAgreement.getId();
        this.plantId = sharingAgreement.getPlantId();
        this.name = sharingAgreement.getName();
        this.notes = sharingAgreement.getNotes();
        this.status = sharingAgreement.getStatus();
        this.nominalPowerKW = sharingAgreement.getNominalPowerKW();
        this.createdAt = sharingAgreement.getCreatedAt();
        this.createdBy = sharingAgreement.getCreatedBy();
        this.updatedAt = sharingAgreement.getUpdatedAt();
        this.updatedBy = sharingAgreement.getUpdatedBy();
        this.distributorFileSentOn = sharingAgreement.getDistributorFileSentOn();
        this.file = sharingAgreement.getFile() == null ? null : new SharingAgreementFileResponse(
                sharingAgreement.getFile().getId(),
                sharingAgreement.getFile().getFilename(),
                sharingAgreement.getFile().getUploadedAt());
        this.capabilities = capabilities;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPlantId() {
        return plantId;
    }

    public String getName() {
        return name;
    }

    public String getNotes() {
        return notes;
    }

    public SharingAgreementStatus getStatus() {
        return status;
    }

    public BigDecimal getNominalPowerKW() {
        return nominalPowerKW;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public LocalDate getDistributorFileSentOn() {
        return distributorFileSentOn;
    }

    public SharingAgreementFileResponse getFile() {
        return file;
    }

    public SharingAgreementCapabilitiesResponse getCapabilities() {
        return capabilities;
    }
}

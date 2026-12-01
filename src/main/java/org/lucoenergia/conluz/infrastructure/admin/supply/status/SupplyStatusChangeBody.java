package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

@Schema(requiredProperties = {"effectiveDate"})
public class SupplyStatusChangeBody {

    @Schema(description = "The first day of the supply's new status: the day it left its community, or the day it rejoined it. It cannot be later than today in the community's time zone, nor earlier than the date of the supply's last status change.",
            example = "2026-07-01")
    @NotNull
    private LocalDate effectiveDate;

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public void setEffectiveDate(LocalDate effectiveDate) {
        this.effectiveDate = effectiveDate;
    }
}

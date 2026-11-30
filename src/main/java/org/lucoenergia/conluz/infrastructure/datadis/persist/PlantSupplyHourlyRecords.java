package org.lucoenergia.conluz.infrastructure.datadis.persist;

import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.production.datadis.DatadisProduction;
import org.lucoenergia.conluz.infrastructure.production.datadis.DatadisProductionMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * The hourly records of a plant's own supply, split into what is stored for it: its production and its consumption
 * with the surplus zeroed.
 *
 * <p>For a plant supply the surplus is the energy the plant produced, so it is stored as production. The consumption
 * is then stored with its surplus zeroed out (on copies, leaving the original records untouched) to avoid counting the
 * same energy as both surplus and production. Both keep the instants already resolved for the consumption records, so
 * a record and the production derived from it are stored at the same instant (DHI-003).</p>
 *
 * <p>Every writer of hourly consumption for a plant supply goes through here, so they all store it the same way.</p>
 */
public final class PlantSupplyHourlyRecords {

    private final List<DatadisHourlyRecord<DatadisProduction>> productions;
    private final List<DatadisHourlyRecord<DatadisConsumption>> zeroedConsumptions;

    private PlantSupplyHourlyRecords(List<DatadisHourlyRecord<DatadisProduction>> productions,
                                     List<DatadisHourlyRecord<DatadisConsumption>> zeroedConsumptions) {
        this.productions = productions;
        this.zeroedConsumptions = zeroedConsumptions;
    }

    public static PlantSupplyHourlyRecords of(List<DatadisHourlyRecord<DatadisConsumption>> consumptions,
                                              DatadisProductionMapper productionMapper) {
        List<DatadisHourlyRecord<DatadisProduction>> productions = new ArrayList<>(consumptions.size());
        List<DatadisHourlyRecord<DatadisConsumption>> zeroedConsumptions = new ArrayList<>(consumptions.size());
        for (DatadisHourlyRecord<DatadisConsumption> consumption : consumptions) {
            productions.add(new DatadisHourlyRecord<>(consumption.instant(),
                    productionMapper.map(consumption.record())));
            zeroedConsumptions.add(new DatadisHourlyRecord<>(consumption.instant(),
                    copyWithZeroSurplus(consumption.record())));
        }
        return new PlantSupplyHourlyRecords(productions, zeroedConsumptions);
    }

    /**
     * @return the production derived from the surplus of each record, at the record's instant
     */
    public List<DatadisHourlyRecord<DatadisProduction>> productions() {
        return productions;
    }

    /**
     * @return a copy of each record with its surplus set to 0, at the record's instant
     */
    public List<DatadisHourlyRecord<DatadisConsumption>> zeroedConsumptions() {
        return zeroedConsumptions;
    }

    private static DatadisConsumption copyWithZeroSurplus(DatadisConsumption original) {
        DatadisConsumption copy = new DatadisConsumption();
        copy.setCups(original.getCups());
        copy.setDate(original.getDate());
        copy.setTime(original.getTime());
        copy.setConsumptionKWh(original.getConsumptionKWh());
        copy.setObtainMethod(original.getObtainMethod());
        copy.setSurplusEnergyKWh(0f);
        copy.setGenerationEnergyKWh(original.getGenerationEnergyKWh());
        copy.setSelfConsumptionEnergyKWh(original.getSelfConsumptionEnergyKWh());
        return copy;
    }
}

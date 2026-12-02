package org.lucoenergia.conluz.infrastructure.production.huawei;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.lucoenergia.conluz.domain.production.huawei.HuaweiConfig;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Removes what a test wrote for a Huawei station, in every Huawei measurement. No port deletes production: the
 * application never does.
 */
@Profile("test")
@Component
public class HuaweiProductionInfluxFixture {

    private static final List<String> MEASUREMENTS = List.of(
            HuaweiConfig.HUAWEI_REAL_TIME_PRODUCTION_MEASUREMENT,
            HuaweiConfig.HUAWEI_HOURLY_PRODUCTION_MEASUREMENT,
            HuaweiConfig.HUAWEI_MONTHLY_PRODUCTION_MEASUREMENT,
            HuaweiConfig.HUAWEI_YEARLY_PRODUCTION_MEASUREMENT);

    private final InfluxDbConnectionManager influxDbConnectionManager;

    public HuaweiProductionInfluxFixture(InfluxDbConnectionManager influxDbConnectionManager) {
        this.influxDbConnectionManager = influxDbConnectionManager;
    }

    public void clear(String stationCode) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            for (String measurement : MEASUREMENTS) {
                connection.query(new Query(String.format("DROP SERIES FROM \"%s\" WHERE \"station_code\" = '%s'",
                        measurement, stationCode.replace("\\", "\\\\").replace("'", "\\'"))));
            }
        }
    }
}

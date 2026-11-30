package org.lucoenergia.conluz.infrastructure.shared.db.influxdb;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A connection manager whose every query answers an error, as InfluxDB does when it refuses a query. The test
 * container never answers one that quotes the query, so the error is chosen by the test.
 */
public final class FailingQueryInflux {

    private FailingQueryInflux() {
    }

    public static InfluxDbConnectionManager answering(String error) {
        QueryResult result = new QueryResult();
        result.setError(error);
        InfluxDB connection = mock(InfluxDB.class);
        when(connection.query(any(Query.class))).thenReturn(result);
        InfluxDbConnectionManager connectionManager = mock(InfluxDbConnectionManager.class);
        when(connectionManager.getConnection()).thenReturn(connection);
        return connectionManager;
    }
}

# Purging orphaned time series by hand

How an operator finds the time series in InfluxDB that no supply owns any more, and purges them.

> This document contains **no environment-specific values**. Hostnames, credentials, database names and backup
> locations belong in the operator's private deployment configuration ([deployment
> boundary](../../AGENTS.md#deployment--infrastructure-boundary)) and in gitignored `.env` files on the host. Every
> query below takes its values as placeholders in angle brackets: `<tag value>`, `<ROOT>`, `<PREFIX>`. `$INFLUX_DB`
> is the InfluxDB database, as in `recompute-consumption-pre-aggregates.md`.

---

## 1. When it applies

Deleting a supply (`deleteSupply`) purges its time series once the deletion has committed (SUP-001, SUP-022). This
procedure covers what that purge leaves behind:

- **A purge that failed.** The deletion answered `PARTIAL` or `FAILED`, and the log holds one ERROR line per
  measurement that could not be purged: `Could not purge measurement <measurement> of deleted supply <supply id>`.
  The line names neither the CUPS nor the prefix (SUP-023), and the supply row is gone, so the series are found with
  the listing below, not from the log.
- **Deletions made before #656**, when no purge ran. Running this procedure once after upgrading is an upgrade action.

The purge is irreversible. Datadis data can only be synced again within Datadis's two-year window, and Shelly data
cannot be recovered at all. Check every value before purging it.

---

## 2. What is keyed by supply

| Source | Measurements | Tag | Written under |
| --- | --- | --- | --- |
| Datadis consumption | `datadis_consumption_kwh`, `datadis_consumption_kwh_month`, `datadis_consumption_kwh_year` | `cups` | the supply's code; the e-distribución import writes here too |
| Datadis production | `datadis_production_kwh`, `datadis_production_kwh_month`, `datadis_production_kwh_year` | `cups` | the supply's code |
| Shelly | `shelly_consumption_kw`, `shelly_consumption_kwh` | `prefix` | the supply's Shelly MQTT prefix |

A CUPS has 20 or 22 characters (SUP-006), and the same point may have series under its 20-character root and under
the root followed by any two characters, in any case. A `cups` tag value therefore **belongs to a supply** when:

- the supply's code has 20 or 22 characters, and the tag value has 20 or 22 characters and the same first 20
  characters, ignoring case; or
- the supply's code has another length (stored before SUP-006), and the tag value is that code, ignoring case.

A `prefix` tag value belongs to a supply when it is the supply's prefix, exactly.

`shelly_mqtt_power_messages` is keyed by MQTT host and topic, not by supply, and is out of scope (an accepted
exception of the supplies spec).

---

## 3. List the tag values in InfluxDB

The `cups` values of the six Datadis measurements:

<!-- runbook:list-cups-tag-values -->
```sql
SHOW TAG VALUES FROM "datadis_consumption_kwh", "datadis_consumption_kwh_month", "datadis_consumption_kwh_year", "datadis_production_kwh", "datadis_production_kwh_month", "datadis_production_kwh_year" WITH KEY = "cups"
```

The `prefix` values of the two Shelly measurements:

<!-- runbook:list-prefix-tag-values -->
```sql
SHOW TAG VALUES FROM "shelly_consumption_kw", "shelly_consumption_kwh" WITH KEY = "prefix"
```

Run each with `influx -database "$INFLUX_DB" -execute '<statement>' -format csv`. A value can appear once per
measurement; keep each distinct value once.

---

## 4. Keep the values no supply owns

Paste the distinct values into the `VALUES` list of each query, one `('<tag value>')` per value, and run it against
PostgreSQL. Both queries are read-only.

The orphaned `cups` values:

<!-- runbook:orphaned-cups -->
```sql
WITH tag(value) AS (VALUES ('<tag value>'), ('<tag value>'))
SELECT DISTINCT tag.value FROM tag
WHERE NOT EXISTS (
    SELECT 1 FROM supplies s
    WHERE CASE
              WHEN length(s.code) IN (20, 22)
                  THEN length(tag.value) IN (20, 22) AND upper(left(tag.value, 20)) = upper(left(s.code, 20))
              ELSE upper(tag.value) = upper(s.code)
          END)
ORDER BY tag.value;
```

The orphaned `prefix` values:

<!-- runbook:orphaned-prefixes -->
```sql
WITH tag(value) AS (VALUES ('<tag value>'), ('<tag value>'))
SELECT DISTINCT tag.value FROM tag
WHERE NOT EXISTS (SELECT 1 FROM supplies_shelly sh WHERE sh.mqtt_prefix = tag.value)
ORDER BY tag.value;
```

Check each value before purging it:

- A Shelly prefix that was never registered for a supply is also listed: Conluz stores the messages of every device
  that publishes on its MQTT broker. Purge it only if it is the prefix of a deleted supply.
- A supply can be registered again with the same CUPS, or given the same prefix, between the listing and the purge.
  Run step 4 again just before purging a value.

---

## 5. Purge a value

These are the statements `deleteSupply` runs. Run each statement of a value against all of its measurements.

For an orphaned `cups` value of 20 or 22 characters, `<ROOT>` is its first 20 characters, upper-cased. Every
punctuation character in it is preceded by `\`, and that includes a `/`:

<!-- runbook:purge-cups -->
```sql
DROP SERIES FROM "datadis_consumption_kwh" WHERE "cups" =~ /^(?i)<ROOT>(..)?$/
DROP SERIES FROM "datadis_consumption_kwh_month" WHERE "cups" =~ /^(?i)<ROOT>(..)?$/
DROP SERIES FROM "datadis_consumption_kwh_year" WHERE "cups" =~ /^(?i)<ROOT>(..)?$/
DROP SERIES FROM "datadis_production_kwh" WHERE "cups" =~ /^(?i)<ROOT>(..)?$/
DROP SERIES FROM "datadis_production_kwh_month" WHERE "cups" =~ /^(?i)<ROOT>(..)?$/
DROP SERIES FROM "datadis_production_kwh_year" WHERE "cups" =~ /^(?i)<ROOT>(..)?$/
```

For a value of any other length, use the same statements with `/^(?i)<ROOT>$/`, where `<ROOT>` is the whole value,
upper-cased and escaped the same way.

For an orphaned `prefix` value, write `<PREFIX>` exactly, with `\` before every `'` and every `\`:

<!-- runbook:purge-prefix -->
```sql
DROP SERIES FROM "shelly_consumption_kw" WHERE "prefix" = '<PREFIX>'
DROP SERIES FROM "shelly_consumption_kwh" WHERE "prefix" = '<PREFIX>'
```

---

## 6. Check it is done

Run steps 3 and 4 again. The purged values no longer appear in step 3, and the queries of step 4 return no row for
them. `DROP SERIES` removes the tag value from the index too, so a purged value does not linger in the listing.

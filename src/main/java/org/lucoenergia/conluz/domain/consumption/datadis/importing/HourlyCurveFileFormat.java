package org.lucoenergia.conluz.domain.consumption.datadis.importing;

/**
 * The format of a distributor's hourly curve file, declared by whoever uploads it. A file is validated only against
 * the format declared for it, never recognised from its content (HCU-001).
 */
public enum HourlyCurveFileFormat {

    /**
     * The hourly CSV e-distribución serves in its private area ("Datos horarios", "Todas las magnitudes de energía"):
     * {@code CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO}, {@code ;} separated, with a decimal comma.
     */
    EDISTRIBUCION
}

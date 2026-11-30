package org.lucoenergia.conluz.domain.consumption.datadis.importing;

/**
 * The header of an hourly curve file is not the one of the format declared for it: the file is another format, or
 * another kind of file, and none of its rows is read.
 */
public class HourlyCurveFileHeaderInvalidException extends RuntimeException {

    private final HourlyCurveFileFormat format;

    public HourlyCurveFileHeaderInvalidException(HourlyCurveFileFormat format) {
        super("The header of the hourly curve file is not the one of the " + format + " format.");
        this.format = format;
    }

    public HourlyCurveFileFormat getFormat() {
        return format;
    }
}

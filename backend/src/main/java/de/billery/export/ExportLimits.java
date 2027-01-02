package de.billery.export;

/** Effective limits for a GoBD archive or a complete audit package. */
public record ExportLimits(
    int documents, int withFiles, long bytes, int days, int concurrent, long minutes) {}

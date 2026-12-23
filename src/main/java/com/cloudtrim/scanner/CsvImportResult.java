package com.cloudtrim.scanner;

public record CsvImportResult(int resourcesImported, int findingsAdded, boolean savingsSnapshotCaptured) {}

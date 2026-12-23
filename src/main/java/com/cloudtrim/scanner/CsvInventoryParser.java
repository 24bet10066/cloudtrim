package com.cloudtrim.scanner;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class CsvInventoryParser {
    private static final Set<String> REQUIRED_HEADERS = Set.of(
            "provider", "resource_type", "external_id", "name", "region",
            "environment", "status", "monthly_cost_usd");
    private static final Set<String> OPTIONAL_HEADERS = Set.of(
            "average_cpu_percent", "running_days", "size_gb", "tier",
            "running24x7", "attachment_status");
    private static final Set<String> RESOURCE_TYPES = Set.of(
            "VM", "STORAGE_VOLUME", "PUBLIC_IP", "DATABASE");
    private static final int MAX_ROWS = 1000;

    public ParsedCsvInventory parse(byte[] fileContent) {
        String csv = new String(fileContent, StandardCharsets.UTF_8);
        if (csv.startsWith("\uFEFF")) {
            csv = csv.substring(1);
        }
        try (CSVParser parser = CSVParser.parse(new StringReader(csv),
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
                        .setIgnoreEmptyLines(true).setTrim(true).get())) {
            List<String> headerNames = parser.getHeaderNames();
            if (headerNames.isEmpty() || new HashSet<>(headerNames).size() != headerNames.size()) {
                throw invalid("CSV must contain one unique header row.");
            }
            Set<String> headers = Set.copyOf(headerNames);
            if (!headers.containsAll(REQUIRED_HEADERS)) {
                Set<String> missing = new HashSet<>(REQUIRED_HEADERS);
                missing.removeAll(headers);
                throw invalid("CSV is missing required headers: " + String.join(", ", missing));
            }
            Set<String> unexpected = new HashSet<>(headers);
            unexpected.removeAll(REQUIRED_HEADERS);
            unexpected.removeAll(OPTIONAL_HEADERS);
            if (!unexpected.isEmpty()) {
                throw invalid("CSV contains unsupported headers: " + String.join(", ", unexpected));
            }

            List<ScannedResource> resources = new ArrayList<>();
            String provider = null;
            for (CSVRecord record : parser) {
                if (!record.isConsistent()) {
                    throw invalid("CSV row " + record.getRecordNumber() + " has the wrong number of columns.");
                }
                if (resources.size() >= MAX_ROWS) {
                    throw invalid("CSV may contain at most " + MAX_ROWS + " resource rows.");
                }
                String rowProvider = value(record, "provider").toUpperCase(Locale.ROOT);
                if (!Set.of("AWS", "AZURE").contains(rowProvider)) {
                    throw invalid("CSV row " + record.getRecordNumber() + " has an unsupported provider.");
                }
                if (provider != null && !provider.equals(rowProvider)) {
                    throw invalid("A CSV import must contain resources from only one provider.");
                }
                provider = rowProvider;

                String resourceType = value(record, "resource_type").toUpperCase(Locale.ROOT);
                if (!RESOURCE_TYPES.contains(resourceType)) {
                    throw invalid("CSV row " + record.getRecordNumber() + " has an unsupported resource type.");
                }
                String externalId = requiredValue(record, "external_id");
                String name = requiredValue(record, "name");
                String region = requiredValue(record, "region");
                String environment = requiredValue(record, "environment");
                String status = requiredValue(record, "status").toUpperCase(Locale.ROOT);
                validateLength(record, "external_id", externalId, 255);
                validateLength(record, "name", name, 255);
                validateLength(record, "region", region, 100);
                validateLength(record, "environment", environment, 64);
                validateLength(record, "status", status, 32);
                if (!externalId.matches("[A-Za-z0-9._:/-]+")
                        || !region.matches("[A-Za-z0-9-]+")) {
                    throw invalid("CSV row " + record.getRecordNumber()
                            + " has an invalid external_id or region.");
                }
                BigDecimal monthlyCost = decimal(record, "monthly_cost_usd");
                if (monthlyCost.signum() < 0) {
                    throw invalid("CSV row " + record.getRecordNumber() + " has a negative monthly cost.");
                }
                monthlyCost = monthlyCost.setScale(2, RoundingMode.HALF_UP);
                if (monthlyCost.precision() > 12) {
                    throw invalid("CSV row " + record.getRecordNumber() + " has a monthly cost outside the supported range.");
                }

                Map<String, Object> metadata = new HashMap<>();
                optionalDecimal(record, "average_cpu_percent", metadata, "averageCpuPercent");
                optionalInteger(record, "running_days", metadata, "runningDays");
                optionalInteger(record, "size_gb", metadata, "sizeGb");
                optionalText(record, "tier", metadata, "tier");
                optionalBoolean(record, "running24x7", metadata, "running24x7");
                optionalText(record, "attachment_status", metadata, "attachmentStatus");
                resources.add(new ScannedResource(externalId, resourceType, name, region, environment,
                        status, monthlyCost, Map.copyOf(metadata)));
            }
            if (resources.isEmpty()) {
                throw invalid("CSV must contain at least one resource row.");
            }
            return new ParsedCsvInventory(provider, List.copyOf(resources));
        } catch (IOException exception) {
            throw invalid("CSV file is malformed.");
        }
    }

    private static BigDecimal decimal(CSVRecord record, String column) {
        String value = requiredValue(record, column);
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            throw invalid("CSV row " + record.getRecordNumber() + " has an invalid " + column + ".");
        }
    }

    private static void optionalDecimal(CSVRecord record, String column,
                                        Map<String, Object> metadata, String key) {
        String value = value(record, column);
        if (!value.isEmpty()) {
            try {
                double parsed = Double.parseDouble(value);
                if (!Double.isFinite(parsed)
                        || ("average_cpu_percent".equals(column) && (parsed < 0 || parsed > 100))) {
                    throw new NumberFormatException();
                }
                metadata.put(key, parsed);
            } catch (NumberFormatException exception) {
                throw invalid("CSV row " + record.getRecordNumber() + " has an invalid " + column + ".");
            }
        }
    }

    private static void optionalInteger(CSVRecord record, String column,
                                        Map<String, Object> metadata, String key) {
        String value = value(record, column);
        if (!value.isEmpty()) {
            try {
                int parsed = Integer.parseInt(value);
                if (parsed < 0) {
                    throw new NumberFormatException();
                }
                metadata.put(key, parsed);
            } catch (NumberFormatException exception) {
                throw invalid("CSV row " + record.getRecordNumber() + " has an invalid " + column + ".");
            }
        }
    }

    private static void optionalBoolean(CSVRecord record, String column,
                                        Map<String, Object> metadata, String key) {
        String value = value(record, column);
        if (!value.isEmpty()) {
            if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                throw invalid("CSV row " + record.getRecordNumber() + " has an invalid " + column + ".");
            }
            metadata.put(key, Boolean.parseBoolean(value));
        }
    }

    private static void optionalText(CSVRecord record, String column,
                                     Map<String, Object> metadata, String key) {
        String value = value(record, column);
        if (!value.isEmpty()) {
            metadata.put(key, value);
        }
    }

    private static String requiredValue(CSVRecord record, String column) {
        String value = value(record, column);
        if (value.isEmpty()) {
            throw invalid("CSV row " + record.getRecordNumber() + " is missing " + column + ".");
        }
        return value;
    }

    private static void validateLength(CSVRecord record, String column, String value, int maxLength) {
        if (value.length() > maxLength) {
            throw invalid("CSV row " + record.getRecordNumber() + " has an oversized " + column + ".");
        }
    }

    private static String value(CSVRecord record, String column) {
        return record.isMapped(column) ? record.get(column).trim() : "";
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }

    public record ParsedCsvInventory(String provider, List<ScannedResource> resources) {}
}

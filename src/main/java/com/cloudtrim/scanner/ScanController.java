package com.cloudtrim.scanner;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ScanController {
    private final CloudAccountService accountService;
    private final CsvInventoryParser csvInventoryParser;

    public ScanController(CloudAccountService accountService, CsvInventoryParser csvInventoryParser) {
        this.accountService = accountService;
        this.csvInventoryParser = csvInventoryParser;
    }

    @PostMapping("/scan/demo")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> runDemo() {
        int count = accountService.runDemoScan();
        return Map.of("mode", "DEMO", "resourcesScanned", count);
    }

    @PostMapping(value = "/scans/import-csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public CsvImportResult importCsv(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV file must not be empty.");
        }
        CsvInventoryParser.ParsedCsvInventory inventory = csvInventoryParser.parse(file.getBytes());
        return accountService.importCsv(inventory.provider(), inventory.resources());
    }
}

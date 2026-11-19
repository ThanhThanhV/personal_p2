package com.xdp.inv.migrate.service.backup;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.model.AbstractFileHeader;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.LocalFileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class CompanyBackupArchive {
    static final String SCHEMA = "scm_inv_service";
    static final String MANIFEST = "manifest.json";
    static final int FORMAT = 1;
    // Một dòng lot_history có thể chứa kế hoạch WAC tối đa 32 triệu ký tự trước khi mã hóa.
    static final int MAX_LINE = 64 * 1024 * 1024;
    static final long MAX_EXPANDED = 2L * 1024 * 1024 * 1024;
    private static final long MAX_UPLOAD = MAX_EXPANDED + 16L * 1024 * 1024;
    static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxStringLength(MAX_LINE).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final String SUFFIX = "', 'base64'), 'UTF8')::jsonb) r;";

    private CompanyBackupArchive() {
    }

    record Table(String name, String columns, Set<String> names, ObjectNode types) {
        String qualified() {
            return qualifiedName(SCHEMA, name);
        }

        String prefix() {
            return "INSERT INTO " + qualified() + " (" + columns + ") OVERRIDING SYSTEM VALUE SELECT " + columns
                    + " FROM jsonb_populate_record(NULL::" + qualified() + ", convert_from(decode('";
        }

        String insertBatch() {
            return "INSERT INTO " + qualified() + " (" + columns + ") OVERRIDING SYSTEM VALUE SELECT " + columns
                    + " FROM jsonb_populate_recordset(NULL::" + qualified() + ", CAST(? AS jsonb)) r";
        }
    }

    static String identifier(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    static String qualifiedName(String schema, String table) {
        return identifier(schema) + "." + identifier(table);
    }

    static String sqlLine(Table table, String json) {
        return table.prefix() + Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8)) + SUFFIX;
    }

    static ZipParameters encryptedEntry(String name) {
        ZipParameters parameters = new ZipParameters();
        parameters.setFileNameInZip(name);
        parameters.setEncryptFiles(true);
        parameters.setEncryptionMethod(EncryptionMethod.AES);
        parameters.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256);
        return parameters;
    }

    static Map<String, Long> stage(InputStream upload, char[] password, Path staging,
                                   long company, Map<String, Table> tables)
            throws IOException {
        Path archive = copyUpload(upload, staging);
        return stage(archive, password, staging, company, tables);
    }

    static Path copyUpload(InputStream upload, Path staging) throws IOException {
        Path archive = staging.resolve("upload.zip");
        Files.copy(new SizeLimit(upload, new long[1], MAX_UPLOAD, "File ZIP vượt giới hạn tải lên."),
                archive, StandardCopyOption.REPLACE_EXISTING);
        return archive;
    }

    static JsonNode readManifest(Path archive, char[] password) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile(), password)) {
            FileHeader manifestEntry = null;
            for (FileHeader entry : zip.getFileHeaders()) {
                if (!isEncryptedEntry(entry)) {
                    throw new IllegalArgumentException("ZIP phải là file backup được export với mật khẩu AES-256.");
                }
                if (MANIFEST.equals(entry.getFileName())) {
                    if (manifestEntry != null) {
                        throw new IllegalArgumentException("ZIP bị trùng manifest.json.");
                    }
                    manifestEntry = entry;
                }
            }
            if (manifestEntry == null) {
                throw new IllegalArgumentException("ZIP thiếu manifest.json. Vui lòng tải lại file backup.");
            }
            long[] expanded = {0};
            try (FileInputStream input = new FileInputStream(archive.toFile());
                 BufferedReader reader = entryReader(input, manifestEntry, password, expanded)) {
                String line = readLine(reader);
                if (line == null || readLine(reader) != null) {
                    throw new IllegalArgumentException("Manifest rỗng hoặc sai định dạng.");
                }
                JsonNode manifest = JSON.readTree(line);
                if (manifest == null || manifest.path("format").asInt() != FORMAT
                        || !SCHEMA.equals(manifest.path("schema").asText())) {
                    throw new IllegalArgumentException("Manifest không đúng định dạng backup SCM Inventory.");
                }
                return manifest;
            }
        }
    }

    static Map<String, Long> stage(Path archive, char[] password, Path staging,
                                   long company, Map<String, Table> tables)
            throws IOException {
        Map<String, Long> counts = new LinkedHashMap<>();
        long[] expanded = {0};
        try (ZipFile zip = new ZipFile(archive.toFile(), password)) {
            List<FileHeader> entries = zip.getFileHeaders();
            FileHeader manifestEntry = null;
            Map<String, FileHeader> tableEntries = new LinkedHashMap<>();
            if (zip.isSplitArchive()) {
                throw new IllegalArgumentException("Vui lòng tải lên một file ZIP backup đầy đủ.");
            }
            for (FileHeader entry : entries) {
                String name = entry.getFileName();
                if (!isEncryptedEntry(entry)) {
                    throw new IllegalArgumentException("ZIP phải là file backup được export với mật khẩu AES-256.");
                }
                if (MANIFEST.equals(name) && manifestEntry == null) {
                    manifestEntry = entry;
                    continue;
                }
                String tableName = name.endsWith(".sql") ? name.substring(0, name.length() - 4) : "";
                if (!tables.containsKey(tableName) || tableEntries.putIfAbsent(tableName, entry) != null) {
                    throw new IllegalArgumentException("ZIP chứa file bảng ngoài phạm vi hoặc bị trùng.");
                }
            }
            if (manifestEntry == null) {
                throw new IllegalArgumentException("ZIP thiếu manifest.json. Vui lòng tải lại file backup.");
            }
            JsonNode manifest;
            try (FileInputStream input = new FileInputStream(archive.toFile());
                 BufferedReader reader = entryReader(input, manifestEntry, password, expanded)) {
                String line = readLine(reader);
                if (line == null || readLine(reader) != null) {
                    throw new IllegalArgumentException("Manifest rỗng hoặc sai định dạng.");
                }
                manifest = JSON.readTree(line);
            }
            if (manifest == null || manifest.path("format").asInt() != FORMAT
                    || !SCHEMA.equals(manifest.path("schema").asText())) {
                throw new IllegalArgumentException("Manifest không đúng định dạng backup SCM Inventory.");
            }
            requireCid(manifest.path("companyId"), company, MANIFEST);
            Map<String, Long> expected = validateManifest(manifest.path("tables"), tables, tableEntries.keySet());
            for (Map.Entry<String, FileHeader> tableEntry : tableEntries.entrySet()) {
                String tableName = tableEntry.getKey();
                ObjectNode columnTypes = (ObjectNode) manifest.path("tables").path(tableName).path("columns");
                Table archiveTable = tableForManifest(tableName, columnTypes);
                long expectedRows = expected.get(tableName);
                Set<String> expectedColumns = columnsFromManifest(manifest.path("tables").path(tableName));
                long row = 0;
                try (FileInputStream input = new FileInputStream(archive.toFile());
                     BufferedReader reader = entryReader(input, tableEntry.getValue(), password, expanded);
                     BufferedWriter writer = Files.newBufferedWriter(staging.resolve(tableName + ".sql"))) {
                    String line;
                    while ((line = readLine(reader)) != null) {
                        row++;
                        if (row > expectedRows) {
                            throw new IllegalArgumentException("File " + tableName + ".sql có nhiều hơn "
                                    + expectedRows + " dòng khai báo trong manifest. Chưa xóa dữ liệu.");
                        }
                        writer.write(decode(archiveTable, line, company, row, expectedColumns).toString());
                        writer.newLine();
                    }
                }
                if (row != expectedRows) {
                    throw new IllegalArgumentException("File " + tableName + ".sql có " + row + " dòng, manifest "
                            + "khai báo " + expectedRows + " dòng. Chưa xóa dữ liệu.");
                }
                counts.put(tableName, row);
            }
        }
        return counts;
    }

    private static Set<String> columnsFromManifest(JsonNode description) {
        if (!description.path("columns").isObject()) {
            throw new IllegalArgumentException("Manifest thiếu danh sách cột.");
        }
        return description.path("columns").properties().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private static Table tableForManifest(String tableName, ObjectNode types) {
        List<String> names = types.properties().stream().map(Map.Entry::getKey).toList();
        String columns = names.stream().map(CompanyBackupArchive::identifier).collect(Collectors.joining(","));
        return new Table(tableName, columns, Set.copyOf(names), types);
    }

    private static Map<String, Long> validateManifest(JsonNode descriptors, Map<String, Table> tables,
                                                      Set<String> files) {
        if (!tables.keySet().containsAll(files)) {
            throw new IllegalArgumentException("ZIP chứa bảng ngoài schema hiện tại. Chưa xóa dữ liệu.");
        }
        if (!descriptors.isObject()) {
            throw new IllegalArgumentException("Danh sách bảng trong manifest không khớp schema đích. "
                    + "Chưa xóa dữ liệu.");
        }
        List<String> missing = descriptors.properties().stream().map(Map.Entry::getKey)
                .filter(table -> !files.contains(table)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("ZIP không có đủ bộ bảng trong manifest. Thiếu file: " + missing
                    + ". Chưa xóa dữ liệu.");
        }
        if (descriptors.size() != files.size()) {
            throw new IllegalArgumentException("Danh sách bảng trong manifest không khớp schema đích. "
                    + "Chưa xóa dữ liệu.");
        }
        Map<String, Long> expected = new LinkedHashMap<>();
        for (Table table : tables.values()) {
            if (!files.contains(table.name())) {
                continue;
            }
            JsonNode description = descriptors.path(table.name());
            JsonNode rows = description.path("rows");
            if (!rows.isIntegralNumber() || !rows.canConvertToLong() || rows.longValue() < 0) {
                throw new IllegalArgumentException("Số dòng của bảng " + table.name() + " trong manifest không hợp lệ. "
                        + "Chưa xóa dữ liệu.");
            }
            if (!description.path("columns").isObject() || !description.path("columns").properties().stream()
                    .allMatch(entry -> table.types().has(entry.getKey())
                            && table.types().path(entry.getKey()).equals(entry.getValue()))) {
                throw new IllegalArgumentException("Danh sách hoặc kiểu cột của bảng " + table.name()
                        + " khác schema đích. Chưa xóa dữ liệu.");
            }
            if (!description.path("indexes").isArray()) {
                throw new IllegalArgumentException("Danh sách index của bảng " + table.name()
                        + " không hợp lệ. Chưa xóa dữ liệu.");
            }
            expected.put(table.name(), rows.longValue());
        }
        return expected;
    }

    private static boolean isEncryptedEntry(AbstractFileHeader entry) {
        return !entry.isDirectory() && entry.isEncrypted() && entry.getEncryptionMethod() == EncryptionMethod.AES
                && entry.getAesExtraDataRecord() != null
                && entry.getAesExtraDataRecord().getAesKeyStrength() == AesKeyStrength.KEY_STRENGTH_256;
    }

    private static BufferedReader entryReader(FileInputStream input, FileHeader entry, char[] password, long[] expanded)
            throws IOException {
        input.getChannel().position(entry.getOffsetLocalHeader());
        ZipInputStream stream = new ZipInputStream(input, password, StandardCharsets.UTF_8);
        LocalFileHeader local = stream.getNextEntry(entry, false);
        if (local == null || !entry.getFileName().equals(local.getFileName()) || !isEncryptedEntry(local)) {
            stream.close();
            throw new ZipException("ZIP local entry does not match the encrypted file header");
        }
        return new BufferedReader(new InputStreamReader(
                new SizeLimit(stream, expanded, MAX_EXPANDED, "Dữ liệu ZIP sau giải nén vượt 2 GiB."),
                StandardCharsets.UTF_8));
    }

    private static ObjectNode decode(Table table, String line, long company, long row,
                                     Set<String> expectedColumns) throws IOException {
        String address = table.name() + ".sql, dòng " + row;
        String prefix = table.prefix();
        if (!line.startsWith(prefix) || !line.endsWith(SUFFIX) || line.length() <= prefix.length() + SUFFIX.length()) {
            throw new IllegalArgumentException("Câu INSERT sai định dạng tại " + address);
        }
        JsonNode value;
        try {
            String payload = line.substring(prefix.length(), line.length() - SUFFIX.length());
            value = JSON.readTree(Base64.getDecoder().decode(payload));
        } catch (IOException | IllegalArgumentException failure) {
            throw new IllegalArgumentException("Dữ liệu INSERT không hợp lệ tại " + address, failure);
        }
        if (!(value instanceof ObjectNode data) || !data.properties().stream().map(Map.Entry::getKey)
                .collect(Collectors.toSet()).equals(expectedColumns)) {
            throw new IllegalArgumentException("Danh sách cột không hợp lệ tại " + address);
        }
        requireCid(data.get("company_id"), company, address);
        return data;
    }

    private static void requireCid(JsonNode value, long company, String address) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() != company) {
            String found = value != null && value.isIntegralNumber() ? value.asText() : "thiếu hoặc sai kiểu";
            throw new IllegalArgumentException("CID không khớp tại " + address + " (API " + company
                    + ", trong file " + found + "). Chưa xóa hoặc ghi dữ liệu.");
        }
    }

    private static String readLine(BufferedReader reader) throws IOException {
        StringBuilder line = new StringBuilder();
        int value;
        while ((value = reader.read()) != -1 && value != '\n') {
            if (line.length() == MAX_LINE) {
                throw new IllegalArgumentException("Một dòng trong ZIP vượt giới hạn kích thước cho phép.");
            }
            line.append((char) value);
        }
        return value == -1 && line.isEmpty() ? null : line.toString();
    }

    private static final class SizeLimit extends FilterInputStream {
        private final long[] count;
        private final long maximum;
        private final String message;

        private SizeLimit(InputStream input, long[] count, long maximum, String message) {
            super(input);
            this.count = count;
            this.maximum = maximum;
            this.message = message;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count > 0 && (this.count[0] += count) > maximum) {
                throw new IllegalArgumentException(message);
            }
            return count;
        }
    }
}

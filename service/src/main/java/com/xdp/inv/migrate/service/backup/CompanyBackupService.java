package com.xdp.inv.migrate.service.backup;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.service.backup.CompanyBackupArchive.Table;
import lombok.RequiredArgsConstructor;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.migrate.service.backup.CompanyBackupArchive.FORMAT;
import static com.xdp.inv.migrate.service.backup.CompanyBackupArchive.JSON;
import static com.xdp.inv.migrate.service.backup.CompanyBackupArchive.MANIFEST;
import static com.xdp.inv.migrate.service.backup.CompanyBackupArchive.SCHEMA;
import static com.xdp.inv.migrate.service.backup.CompanyBackupArchive.identifier;
import static com.xdp.inv.migrate.service.backup.CompanyBackupArchive.qualifiedName;

@Service
@RequiredArgsConstructor
public class CompanyBackupService {
    private static final int BATCH_ROWS = 250;
    private static final int BATCH_CHARS = 4 * 1024 * 1024;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, rollbackFor = Exception.class)
    public Path exportCompany(long cid, Long targetCid, String key) throws IOException {
        requirePositive(cid);
        long destination = targetCid == null ? cid : targetCid;
        requirePositive(destination);
        Map<String, Table> tables = tables();
        ObjectNode manifest = JSON.createObjectNode().put("format", FORMAT).put("schema", SCHEMA)
                .put("sourceCompanyId", cid).put("companyId", destination);
        ObjectNode descriptors = manifest.putObject("tables");
        Path output = Files.createTempFile("scm-inv-backup-", ".zip");
        char[] password = key.trim().toCharArray();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output), password)) {
            long[] bytes = {0};
            long total = 0;
            for (Table table : tables.values()) {
                zip.putNextEntry(CompanyBackupArchive.encryptedEntry(table.name() + ".sql"));
                long rows = exportTable(zip, table, cid, destination, bytes);
                ObjectNode description = descriptors.putObject(table.name()).put("rows", rows);
                description.set("columns", table.types());
                zip.closeEntry();
                total += rows;
            }
            if (total == 0) {
                throw new IllegalArgumentException("Công ty " + cid + " không có dữ liệu để backup.");
            }
            zip.putNextEntry(CompanyBackupArchive.encryptedEntry(MANIFEST));
            writeLine(zip, manifest.toString(), bytes);
            zip.closeEntry();
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(output);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        } finally {
            Arrays.fill(password, '\0');
        }
        return output;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> restoreCompany(long cid, InputStream upload, String key, boolean check)
            throws IOException {
        requirePositive(cid);
        Map<String, Table> tables = tables();
        Path staging = Files.createTempDirectory("scm-inv-restore-");
        char[] password = key.trim().toCharArray();
        try {
            Map<String, Long> counts = CompanyBackupArchive.stage(upload, password, staging, cid, tables);
            long totalRows = counts.values().stream().mapToLong(Long::longValue).sum();
            if (totalRows == 0) {
                throw new IllegalArgumentException("Backup rỗng. Chưa xóa dữ liệu công ty " + cid + ".");
            }
            List<ForeignKey> foreignKeys = foreignKeys();
            List<String> insertOrder = insertOrder(tables.keySet(), foreignKeys);
            lockAndCheckScope(cid, tables, foreignKeys);
            jdbc.execute("SET CONSTRAINTS ALL DEFERRED");
            List<String> deleteOrder = new ArrayList<>(insertOrder);
            Collections.reverse(deleteOrder);
            Map<String, Integer> deleted = new LinkedHashMap<>();
            for (String name : deleteOrder) {
                try {
                    deleted.put(name, jdbc.update("DELETE FROM " + tables.get(name).qualified() + " WHERE company_id=?", cid));
                } catch (DataAccessException failure) {
                    throw databaseFailure("xóa dữ liệu cũ", name, null, failure);
                }
            }
            for (String name : insertOrder) {
                restoreTable(tables.get(name), staging.resolve(name + ".sql"), counts.get(name));
            }
            verifyRestoredScope(cid, tables, foreignKeys, counts);
            try {
                jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
            } catch (DataAccessException failure) {
                throw databaseFailure("kiểm tra khóa ngoại", null, null, failure);
            }
            if (check) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            }
            return Map.of("companyId", cid, "checkOnly", check, "applied", !check, "totalRows", totalRows,
                    "totalTables", tables.size(), "deletedByTable", deleted, "insertedByTable", counts);
        } finally {
            Arrays.fill(password, '\0');
            cleanStaging(staging);
        }
    }

    private long exportTable(ZipOutputStream zip, Table table, long cid, long destination, long[] bytes) {
        return jdbc.query(connection -> {
            PreparedStatement statement = connection.prepareStatement("SELECT to_jsonb(t)::text FROM "
                    + table.qualified() + " t WHERE company_id=?");
            statement.setLong(1, cid);
            statement.setFetchSize(BATCH_ROWS);
            return statement;
        }, (ResultSet rows) -> {
            long count = 0;
            while (rows.next()) {
                try {
                    ObjectNode data = (ObjectNode) JSON.readTree(rows.getString(1));
                    data.retain(table.names());
                    data.put("company_id", destination);
                    writeLine(zip, CompanyBackupArchive.sqlLine(table, data.toString()), bytes);
                    count++;
                } catch (IOException failure) {
                    throw new UncheckedIOException("Không xuất được bảng " + table.name() + ", dòng " + (count + 1), failure);
                }
            }
            return count;
        });
    }

    private void restoreTable(Table table, Path file, long expected) throws IOException {
        long inserted = 0;
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            List<String> batch = new ArrayList<>(BATCH_ROWS);
            int size = 0;
            String row;
            while ((row = reader.readLine()) != null) {
                batch.add(row);
                size += row.length();
                if (batch.size() >= BATCH_ROWS || size >= BATCH_CHARS) {
                    inserted += insertBatch(table, batch, inserted);
                    batch.clear();
                    size = 0;
                }
            }
            if (!batch.isEmpty()) {
                inserted += insertBatch(table, batch, inserted);
            }
        }
        if (inserted != expected) {
            throw new IllegalArgumentException("Số dòng ghi bảng " + table.name() + " không khớp manifest.");
        }
    }

    private int insertBatch(Table table, List<String> batch, long precedingRows) {
        String range = (precedingRows + 1) + "–" + (precedingRows + batch.size());
        try {
            int inserted = jdbc.update(table.insertBatch(), "[" + String.join(",", batch) + "]");
            if (inserted != batch.size()) {
                throw new IllegalArgumentException("Bảng " + table.name() + ", dòng " + range
                        + " bị trigger bỏ qua hoặc ghi thiếu. Toàn bộ restore được hoàn tác.");
            }
            return inserted;
        } catch (DataAccessException failure) {
            throw databaseFailure("ghi dữ liệu backup", table.name(), range, failure);
        }
    }

    private Map<String, Table> tables() {
        Map<String, ObjectNode> columns = new LinkedHashMap<>();
        jdbc.query("""
                SELECT t.relname, a.attname, format_type(a.atttypid,a.atttypmod) column_type, a.attidentity
                FROM pg_class t JOIN pg_namespace n ON n.oid=t.relnamespace
                JOIN pg_attribute a ON a.attrelid=t.oid AND a.attnum>0 AND NOT a.attisdropped AND a.attgenerated=''
                WHERE n.nspname=? AND t.relkind IN ('r','p') AND NOT t.relispartition
                  AND EXISTS (SELECT 1 FROM pg_attribute c WHERE c.attrelid=t.oid AND c.attname='company_id'
                    AND c.attnum>0 AND NOT c.attisdropped)
                ORDER BY t.relname,a.attnum
                """, rows -> {
            columns.computeIfAbsent(rows.getString("relname"), ignored -> JSON.createObjectNode())
                    .put(rows.getString("attname"), rows.getString("column_type") + ":" + rows.getString("attidentity"));
        }, SCHEMA);
        Map<String, Table> tables = new LinkedHashMap<>();
        columns.forEach((name, types) -> {
            if (!name.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
                throw new IllegalArgumentException("Tên bảng không hỗ trợ trong backup " + name);
            }
            String cidType = types.path("company_id").asText();
            if (!Set.of("bigint:", "integer:", "smallint:").contains(cidType)) {
                throw new IllegalArgumentException("Cột company_id của bảng " + name + " có kiểu không hỗ trợ: " + cidType);
            }
            List<String> names = types.properties().stream().map(Map.Entry::getKey).toList();
            String sqlColumns = names.stream().map(CompanyBackupArchive::identifier).collect(Collectors.joining(","));
            tables.put(name, new Table(name, sqlColumns, Set.copyOf(names), types));
        });
        if (tables.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy bảng có company_id trong schema " + SCHEMA);
        }
        return tables;
    }

    private record ForeignKey(String name, String childSchema, String child, String parent,
                              String join, boolean deferOrder) { }

    private List<ForeignKey> foreignKeys() {
        return jdbc.query("""
                SELECT f.conname,cn.nspname child_schema,c.relname child,p.relname parent,
                       f.condeferrable AND f.confdeltype='a' defer_order,
                       (SELECT string_agg('c.'||quote_ident(ca.attname)||'=p.'||quote_ident(pa.attname),' AND ' ORDER BY k.ord)
                        FROM unnest(f.conkey,f.confkey) WITH ORDINALITY k(cn,pn,ord)
                        JOIN pg_attribute ca ON ca.attrelid=f.conrelid AND ca.attnum=k.cn
                        JOIN pg_attribute pa ON pa.attrelid=f.confrelid AND pa.attnum=k.pn) join_columns
                FROM pg_constraint f JOIN pg_class c ON c.oid=f.conrelid JOIN pg_namespace cn ON cn.oid=c.relnamespace
                JOIN pg_class p ON p.oid=f.confrelid JOIN pg_namespace pn ON pn.oid=p.relnamespace
                WHERE f.contype='f' AND f.conparentid=0 AND pn.nspname=?
                ORDER BY cn.nspname,c.relname,f.conname
                """, (row, index) -> new ForeignKey(row.getString("conname"), row.getString("child_schema"),
                row.getString("child"), row.getString("parent"), row.getString("join_columns"),
                row.getBoolean("defer_order")), SCHEMA);
    }

    private List<String> insertOrder(Set<String> tables, List<ForeignKey> keys) {
        Map<String, Set<String>> dependencies = new HashMap<>();
        for (ForeignKey key : keys) {
            if (SCHEMA.equals(key.childSchema()) && tables.contains(key.child()) && tables.contains(key.parent())
                    && !key.child().equals(key.parent()) && !key.deferOrder()) {
                dependencies.computeIfAbsent(key.child(), ignored -> new TreeSet<>()).add(key.parent());
            }
        }
        Set<String> remaining = new TreeSet<>(tables);
        List<String> ordered = new ArrayList<>();
        while (!remaining.isEmpty()) {
            List<String> ready = remaining.stream().filter(name -> Collections.disjoint(remaining,
                    dependencies.getOrDefault(name, Set.of()))).toList();
            if (ready.isEmpty()) {
                throw new IllegalArgumentException("Vòng khóa ngoại không thể trì hoãn giữa các bảng " + remaining);
            }
            ordered.addAll(ready);
            remaining.removeAll(ready);
        }
        return ordered;
    }

    private void lockAndCheckScope(long cid, Map<String, Table> tables, List<ForeignKey> keys) {
        // Khóa theo thứ tự cố định. Giữ cả bảng tham chiếu để không phát sinh dòng ngoài CID giữa check và DELETE.
        Set<String> locks = tables.values().stream().map(Table::qualified).collect(Collectors.toCollection(TreeSet::new));
        keys.stream().filter(key -> tables.containsKey(key.parent()))
                .forEach(key -> locks.add(qualifiedName(key.childSchema(), key.child())));
        try {
            jdbc.execute("LOCK TABLE " + String.join(",", locks) + " IN SHARE ROW EXCLUSIVE MODE NOWAIT");
        } catch (DataAccessException failure) {
            throw databaseFailure("khóa phạm vi restore", null, null, failure);
        }
        if (!tables.equals(tables()) || !keys.equals(foreignKeys())) {
            throw new IllegalArgumentException("Schema thay đổi trong lúc đọc ZIP. Chưa xóa dữ liệu.");
        }
        for (ForeignKey key : keys) {
            if (!tables.containsKey(key.parent())) {
                continue;
            }
            boolean included = SCHEMA.equals(key.childSchema()) && tables.containsKey(key.child());
            String sql = "SELECT EXISTS (SELECT 1 FROM " + qualifiedName(key.childSchema(), key.child())
                    + " c JOIN " + tables.get(key.parent()).qualified() + " p ON " + key.join()
                    + " WHERE p.company_id=?" + (included ? " AND c.company_id IS DISTINCT FROM ?" : "") + ")";
            Boolean outside = included ? jdbc.queryForObject(sql, Boolean.class, cid, cid)
                    : jdbc.queryForObject(sql, Boolean.class, cid);
            if (Boolean.TRUE.equals(outside)) {
                throw new IllegalArgumentException("Khóa ngoại " + key.name() + " của " + key.childSchema() + "."
                        + key.child() + " tham chiếu dữ liệu cần thay từ ngoài phạm vi công ty. Chưa xóa dữ liệu.");
            }
        }
    }

    private static IllegalArgumentException databaseFailure(String operation, String table, String rows,
                                                            DataAccessException failure) {
        Throwable cause = failure.getMostSpecificCause();
        String state = cause instanceof SQLException sql ? sql.getSQLState() : "không rõ";
        String reason = switch (String.valueOf(state)) {
            case "23505" -> "Trùng khóa chính hoặc mã duy nhất, có thể ID đang thuộc công ty khác.";
            case "23503" -> "Thiếu bản ghi được tham chiếu hoặc có liên kết chưa xử lý.";
            case "23502", "23514", "22P02", "22003" -> "Giá trị không đúng kiểu hoặc ràng buộc cột.";
            case "55P03", "40P01" -> "Có tác vụ khác đang giữ khóa dữ liệu.";
            default -> "Cơ sở dữ liệu từ chối thao tác.";
        };
        return new IllegalArgumentException("Lỗi " + operation + (table == null ? "" : " tại bảng " + table)
                + (rows == null ? "" : ", dòng " + rows) + " (SQLSTATE " + state + "). " + reason
                + " Restore không commit dữ liệu.", failure);
    }

    private void verifyRestoredScope(long cid, Map<String, Table> tables, List<ForeignKey> keys,
                                     Map<String, Long> counts) {
        for (Table table : tables.values()) {
            Long actual = jdbc.queryForObject("SELECT count(*) FROM " + table.qualified() + " WHERE company_id=?",
                    Long.class, cid);
            if (!counts.get(table.name()).equals(actual)) {
                throw new IllegalArgumentException("Sau restore, bảng " + table.name() + " có " + actual
                        + " dòng của CID " + cid + ", file có " + counts.get(table.name()) + ". Restore được hoàn tác.");
            }
        }
        for (ForeignKey key : keys) {
            if (!SCHEMA.equals(key.childSchema()) || !tables.containsKey(key.child()) || !tables.containsKey(key.parent())) {
                continue;
            }
            Boolean crossTenant = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM " + tables.get(key.child()).qualified()
                    + " c JOIN " + tables.get(key.parent()).qualified() + " p ON " + key.join()
                    + " WHERE c.company_id=? AND p.company_id IS DISTINCT FROM ?)", Boolean.class, cid, cid);
            if (Boolean.TRUE.equals(crossTenant)) {
                throw new IllegalArgumentException("Dữ liệu backup tham chiếu công ty khác qua khóa ngoại " + key.name()
                        + " ở bảng " + key.child() + ". Restore được hoàn tác.");
            }
        }
    }

    private static void writeLine(ZipOutputStream zip, String line, long[] bytes) throws IOException {
        byte[] content = line.getBytes(StandardCharsets.UTF_8);
        if (line.length() > CompanyBackupArchive.MAX_LINE || (bytes[0] += content.length + 1L) > CompanyBackupArchive.MAX_EXPANDED) {
            throw new IllegalArgumentException("Backup vượt giới hạn kích thước có thể restore.");
        }
        zip.write(content);
        zip.write('\n');
    }

    private static void requirePositive(long cid) {
        if (cid <= 0) {
            throw new IllegalArgumentException("CID phải là số nguyên dương.");
        }
    }

    private static void cleanStaging(Path staging) throws IOException {
        try (Stream<Path> entries = Files.list(staging)) {
            for (Path entry : entries.toList()) {
                Files.deleteIfExists(entry);
            }
        }
        Files.deleteIfExists(staging);
    }
}

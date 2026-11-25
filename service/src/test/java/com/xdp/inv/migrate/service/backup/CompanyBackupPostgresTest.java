package com.xdp.inv.migrate.service.backup;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.controller.CompanyBackupMigrationController;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.LocalFileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class CompanyBackupPostgresTest {
    private static final String SCHEMA = "scm_inv_service";
    private static final long SOURCE = 8399534749773824L;
    private static final long TARGET = 1997L;
    private static final String KEY = MigrationKeyPolicy.allowedKeys().iterator().next();
    private final String original = "Hàng \"A\"; \n câu có nháy ' và dấu \\";
    private JdbcTemplate jdbc;
    private CompanyBackupService service;
    private boolean created;

    @BeforeEach
    void initialize() throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_wac_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, System.getenv("WAC_TEST_DB_USER"), "");
        jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo("scm_wac_it");
        assertThat(Path.of(jdbc.queryForObject("SHOW data_directory", String.class)).toRealPath())
                .isEqualTo(Path.of(System.getenv("WAC_TEST_DATA_DIRECTORY")).toRealPath());
        jdbc.execute("CREATE SCHEMA " + SCHEMA);
        created = true;
        jdbc.execute("""
                CREATE TABLE scm_inv_service.parent (
                    id bigint GENERATED ALWAYS AS IDENTITY, company_id bigint NOT NULL, label text,
                    PRIMARY KEY (company_id,id));
                CREATE TABLE scm_inv_service.child (
                    id bigint, company_id bigint NOT NULL, parent_id bigint NOT NULL, amount numeric(38,12),
                    data jsonb, PRIMARY KEY (company_id,id),
                    FOREIGN KEY (company_id,parent_id) REFERENCES scm_inv_service.parent(company_id,id) ON DELETE CASCADE);
                CREATE TABLE scm_inv_service.global_only (id bigint PRIMARY KEY);
                CREATE TABLE scm_inv_service.partitioned (company_id bigint, id bigint, day date)
                    PARTITION BY RANGE (day);
                CREATE TABLE scm_inv_service.partitioned_2026 PARTITION OF scm_inv_service.partitioned
                    FOR VALUES FROM ('2026-01-01') TO ('2027-01-01');
                INSERT INTO scm_inv_service.global_only VALUES (1);
                INSERT INTO scm_inv_service.parent (id,company_id,label) OVERRIDING SYSTEM VALUE
                    VALUES (1,1997,'old'),(2,2000,'other tenant');
                INSERT INTO scm_inv_service.child VALUES (50,1997,1,1,'{}');
                INSERT INTO scm_inv_service.partitioned VALUES (8399534749773824,7,'2026-09-30');
                """);
        jdbc.update("INSERT INTO scm_inv_service.parent (id,company_id,label) OVERRIDING SYSTEM VALUE VALUES (9,?,?)",
                SOURCE, original);
        jdbc.update("INSERT INTO scm_inv_service.child VALUES (11,?,9,1.123456789123,CAST(? AS jsonb))",
                SOURCE, "{\"name\":\"Việt Nam\",\"active\":true}");
        ProxyFactory proxy = new ProxyFactory(new CompanyBackupService(jdbc));
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(source),
                new AnnotationTransactionAttributeSource()));
        service = (CompanyBackupService) proxy.getProxy();
    }

    @AfterEach
    void cleanup() {
        if (created) {
            jdbc.execute("DROP SCHEMA scm_inv_service CASCADE");
        }
    }

    @Test
    void exportIncludesExactRegularAndPartitionedIndexDefinitionsWithoutChangingTenantData() throws Exception {
        jdbc.execute("""
                CREATE INDEX parent_label_idx ON scm_inv_service.parent (company_id, lower(label))
                    WHERE label IS NOT NULL;
                CREATE INDEX partitioned_company_day_idx ON scm_inv_service.partitioned (company_id, day);
                """);
        List<String> tables = List.of("child", "parent", "partitioned");
        Map<String, TableSnapshot> source = snapshots(tables, SOURCE);
        Map<String, TableSnapshot> target = snapshots(tables, TARGET);
        Map<String, TableSnapshot> otherCompany = snapshots(tables, 2000L);

        Map<String, String> entries = unzip(export(TARGET));

        Map<String, Map<String, String>> expected = new LinkedHashMap<>();
        jdbc.query("""
                SELECT tablename,indexname,indexdef FROM pg_indexes
                WHERE schemaname='scm_inv_service' AND tablename IN ('child','parent','partitioned')
                ORDER BY tablename,indexname
                """, row -> {
            expected.computeIfAbsent(row.getString("tablename"), ignored -> new LinkedHashMap<>())
                    .put(row.getString("indexname"), row.getString("indexdef"));
        });
        for (String table : tables) {
            Map<String, String> actual = new LinkedHashMap<>();
            CompanyBackupArchive.JSON.readTree(entries.get("manifest.json")).path("tables").path(table)
                    .path("indexes").forEach(index -> actual.put(index.path("name").asText(),
                            index.path("definition").asText()));
            assertThat(actual).isEqualTo(expected.get(table));
        }
        assertThat(snapshots(tables, SOURCE)).isEqualTo(source);
        assertThat(snapshots(tables, TARGET)).isEqualTo(target);
        assertThat(snapshots(tables, 2000L)).isEqualTo(otherCompany);
    }

    @Test
    void restoreIgnoresDifferentAndMissingIndexesAndPreservesDestinationDefinitions() throws Exception {
        jdbc.execute("""
                CREATE INDEX parent_label_idx ON scm_inv_service.parent (company_id, lower(label))
                    WHERE label IS NOT NULL;
                CREATE INDEX partitioned_company_day_idx ON scm_inv_service.partitioned (company_id, day);
                """);
        byte[] archive = export(TARGET);
        jdbc.execute("""
                DROP INDEX scm_inv_service.parent_label_idx;
                CREATE INDEX parent_label_idx ON scm_inv_service.parent (label, company_id);
                DROP INDEX scm_inv_service.partitioned_company_day_idx;
                """);
        String destinationIndex = jdbc.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname=? AND indexname=?",
                String.class, SCHEMA, "parent_label_idx");
        List<String> tables = List.of("child", "parent", "partitioned");
        Map<String, TableSnapshot> source = snapshots(tables, SOURCE);
        Map<String, TableSnapshot> otherCompany = snapshots(tables, 2000L);

        assertThat(service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, true))
                .containsEntry("applied", false);
        assertOldTarget();
        assertThat(service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, false))
                .containsEntry("applied", true);
        assertThat(snapshots(tables, TARGET)).isEqualTo(source);
        assertThat(snapshots(tables, SOURCE)).isEqualTo(source);
        assertThat(snapshots(tables, 2000L)).isEqualTo(otherCompany);
        assertThat(jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE schemaname=? AND indexname=?",
                String.class, SCHEMA, "parent_label_idx")).isEqualTo(destinationIndex);
        assertThat(jdbc.queryForObject("SELECT to_regclass('scm_inv_service.partitioned_company_day_idx')",
                String.class)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "null", "object", "unsafe"})
    void restoreDoesNotRequireOrExecuteArchiveIndexMetadata(String metadata) throws Exception {
        Map<String, String> entries = unzip(export(TARGET));
        ObjectNode manifest = (ObjectNode) CompanyBackupArchive.JSON.readTree(entries.get("manifest.json"));
        manifest.path("tables").forEach(description -> {
            ObjectNode table = (ObjectNode) description;
            switch (metadata) {
                case "missing" -> table.remove("indexes");
                case "null" -> table.putNull("indexes");
                case "object" -> table.putObject("indexes").put("legacy", true);
                case "unsafe" -> table.putArray("indexes").addObject()
                        .put("name", "untrusted_index")
                        .put("definition", "DELETE FROM scm_inv_service.parent WHERE company_id=2000;");
                default -> throw new IllegalArgumentException(metadata);
            }
        });
        entries.put("manifest.json", manifest.toString());
        List<String> tables = List.of("child", "parent", "partitioned");
        Map<String, TableSnapshot> source = snapshots(tables, SOURCE);
        Map<String, TableSnapshot> otherCompany = snapshots(tables, 2000L);
        restore(entries, true);
        assertOldTarget();
        restore(entries);
        assertThat(snapshots(tables, TARGET)).isEqualTo(source);
        assertThat(snapshots(tables, SOURCE)).isEqualTo(source);
        assertThat(snapshots(tables, 2000L)).isEqualTo(otherCompany);
        assertThat(jdbc.queryForObject("SELECT to_regclass('scm_inv_service.untrusted_index')", String.class))
                .isNull();
    }

    @Test
    void remappedArchiveHasExecutableInsertAndRestoresForeignKeysPrecisionAndPartitionInOneTransaction() throws
            Exception {
        byte[] file = export(TARGET);
        Map<String, String> entries = unzip(file);
        assertThat(entries.keySet()).containsExactly("child.sql", "parent.sql", "partitioned.sql", "manifest.json");
        assertThat(entries.get("manifest.json")).contains("\"companyId\":1997");
        assertThat(entries.get("parent.sql")).startsWith("INSERT INTO \"scm_inv_service\".\"parent\"");
        Map<String, Object> check = service.restoreCompany(TARGET, new ByteArrayInputStream(file), KEY, true);
        assertThat(check.get("checkOnly")).isEqualTo(true);
        assertOldTarget();

        Map<String, Object> restored = service.restoreCompany(TARGET, new ByteArrayInputStream(file), KEY, false);
        assertThat(restored.get("companyId")).isEqualTo(TARGET);
        assertThat(jdbc.queryForObject("SELECT label FROM scm_inv_service.parent WHERE company_id=?", String.class,
                TARGET))
                .isEqualTo(original);
        assertThat(
                jdbc.queryForObject("SELECT amount::text FROM scm_inv_service.child WHERE company_id=?", String.class,
                        TARGET))
                .isEqualTo("1.123456789123");
        assertThat(jdbc.queryForObject("SELECT id FROM scm_inv_service.partitioned WHERE company_id=?", Long.class,
                TARGET))
                .isEqualTo(7L);
        assertThat(jdbc.queryForList("SELECT company_id FROM scm_inv_service.parent ORDER BY company_id", Long.class))
                .containsExactly(TARGET, 2000L, SOURCE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scm_inv_service.global_only", Long.class)).isEqualTo(1L);
        jdbc.update("DELETE FROM scm_inv_service.child WHERE company_id=?", TARGET);
        jdbc.execute(entries.get("child.sql").strip());
        assertThat(jdbc.queryForObject("SELECT parent_id FROM scm_inv_service.child WHERE company_id=?", Long.class,
                TARGET))
                .isEqualTo(9L);
    }

    @Test
    void rejectsMismatchedCidInManifestAndIndividualRowsBeforeDeletion() throws Exception {
        Map<String, String> wrongRow = unzip(export(TARGET));
        wrongRow.put("child.sql", unzip(export(SOURCE)).get("child.sql"));
        assertThatThrownBy(() -> restore(wrongRow)).hasMessageContaining("CID không khớp", "child.sql, dòng 1",
                "1997", Long.toString(SOURCE));
        assertOldTarget();

        Map<String, String> wrongManifest = unzip(export(TARGET));
        wrongManifest.computeIfPresent("manifest.json",
                (name, data) -> data.replace("\"companyId\":1997", "\"companyId\":2000"));
        assertThatThrownBy(() -> restore(wrongManifest)).hasMessageContaining("CID không khớp tại manifest.json");
        assertOldTarget();
    }

    @Test
    void malformedOrIncompleteArchiveAndExternalCascadeCannotDeleteCompanyData() throws Exception {
        Map<String, String> incomplete = unzip(export(TARGET));
        incomplete.remove("child.sql");
        assertThatThrownBy(() -> restore(incomplete)).hasMessageContaining("không có đủ bộ bảng", "child");
        assertOldTarget();

        Map<String, String> unsafe = unzip(export(TARGET));
        unsafe.computeIfPresent("child.sql", (name, data) -> data.replaceFirst("INSERT", "DELETE"));
        assertThatThrownBy(() -> restore(unsafe)).hasMessageContaining("Câu INSERT sai định dạng", "child.sql, dòng 1");
        assertOldTarget();

        Map<String, String> valid = unzip(export(TARGET));
        jdbc.execute("""
                CREATE TABLE scm_inv_service.external_ref (id bigint PRIMARY KEY, cid bigint, parent_id bigint,
                  FOREIGN KEY(cid,parent_id) REFERENCES scm_inv_service.parent(company_id,id) ON DELETE CASCADE);
                INSERT INTO scm_inv_service.external_ref VALUES (1,1997,1);
                """);
        assertThatThrownBy(() -> restore(valid)).hasMessageContaining("external_ref", "ngoài phạm vi công ty");
        assertOldTarget();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scm_inv_service.external_ref", Long.class)).isEqualTo(1L);
    }

    @Test
    void globalIdCollisionRollsBackDeletesAndEarlierInserts() throws Exception {
        jdbc.execute("""
                CREATE TABLE scm_inv_service.unique_ids (id bigint PRIMARY KEY, company_id bigint NOT NULL);
                INSERT INTO scm_inv_service.unique_ids VALUES (500,8399534749773824),(501,1997);
                """);
        byte[] archive = export(TARGET);
        assertThatThrownBy(() -> service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, true))
                .hasMessageContaining("unique_ids", "dòng 1–1", "23505");
        assertOldTarget();
        assertThatThrownBy(() -> service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, false))
                .hasMessageContaining("unique_ids", "dòng 1–1", "23505");
        assertOldTarget();
        assertThat(jdbc.queryForObject("SELECT company_id FROM scm_inv_service.unique_ids WHERE id=500", Long.class))
                .isEqualTo(SOURCE);
        assertThat(jdbc.queryForObject("SELECT company_id FROM scm_inv_service.unique_ids WHERE id=501", Long.class))
                .isEqualTo(TARGET);
    }

    @Test
    void httpExportUsesHeaderCidAndRestoreDefaultsToCheckThenAppliesExplicitly() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CompanyBackupMigrationController(service)).build();
        byte[] sameCidArchive = mvc.perform(post("/migrate-data/company-backup/export").header("cid", SOURCE)
                        .param("key", KEY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(unzip(sameCidArchive).get("manifest.json")).contains("\"companyId\":" + SOURCE);
        byte[] archive = mvc.perform(post("/migrate-data/company-backup/export").header("cid", SOURCE)
                        .param("key", KEY).param("targetCid", Long.toString(TARGET)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(unzip(archive)).containsKey("manifest.json");
        MockMultipartFile file = new MockMultipartFile("file", "backup.zip", "application/zip", archive);
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(file).header("cid", 2000)
                        .param("key", KEY).param("check", "false"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "CID không khớp tại manifest.json (API 2000, trong file 1997). Chưa xóa hoặc ghi dữ liệu."));
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(file).header("cid", TARGET)
                        .param("key", "invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(file).header("cid", TARGET)
                        .param("key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkOnly").value(true))
                .andExpect(jsonPath("$.data.applied").value(false))
                .andExpect(jsonPath("$.message").value("Kiểm tra thành công. Đã thử khôi phục 3 dòng trong 3 bảng"
                        + " cho công ty 1997. Dữ liệu hiện tại được giữ nguyên. Gửi check=false để khôi phục thật."));
        assertOldTarget();
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(file).header("cid", TARGET)
                        .param("key", KEY).param("check", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(true))
                .andExpect(jsonPath("$.message").value("Đã khôi phục 3 dòng trong 3 bảng cho công ty 1997."));
        assertThat(jdbc.queryForObject("SELECT label FROM scm_inv_service.parent WHERE company_id=?", String.class,
                TARGET))
                .isEqualTo(original);
    }

    @Test
    void httpBackupFilenameIncludesSchemaLocalTimestampAndDestinationCidLast() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CompanyBackupMigrationController(service)).build();
        for (Long targetCid : Arrays.asList(null, TARGET)) {
            LocalDateTime before = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).withNano(0);
            String disposition = mvc.perform(post("/migrate-data/company-backup/export").header("cid", SOURCE)
                            .param("key", KEY).param("targetCid", targetCid == null ? "" : targetCid.toString()))
                    .andExpect(status().isOk()).andReturn().getResponse().getHeader("Content-Disposition");
            LocalDateTime after = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).withNano(0);
            long expectedCid = targetCid == null ? SOURCE : targetCid;
            assertThat(disposition).matches("attachment; filename=\"scm_inv_service_[0-9]{8}_[0-9]{6}_"
                    + expectedCid + "\\.zip\"");
            String timestamp = disposition.substring(disposition.indexOf("scm_inv_service_") + 16,
                    disposition.lastIndexOf("_"));
            assertThat(LocalDateTime.parse(timestamp, DateTimeFormatter.ofPattern("ddMMyyyy_HHmmss")))
                    .isBetween(before, after);
        }
    }

    @Test
    void restoreRejectsWrongZipPasswordTruncatedAndUnencryptedFiles() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CompanyBackupMigrationController(service)).build();
        byte[] archive = export(TARGET);
        String otherKey = MigrationKeyPolicy.allowedKeys().stream()
                .filter(key -> !key.equals(KEY)).findFirst().orElseThrow();
        MockMultipartFile file = new MockMultipartFile("file", "backup.zip", "application/zip", archive);
        try (ZipInputStream noPassword = new ZipInputStream(new ByteArrayInputStream(archive))) {
            assertThatThrownBy(noPassword::getNextEntry).isInstanceOf(ZipException.class);
        }
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(file).header("cid", TARGET)
                        .param("key", otherKey).param("check", "false"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMPANY_BACKUP_ZIP_PASSWORD_INVALID"));
        MockMultipartFile truncated = new MockMultipartFile("file", "backup.zip", "application/zip",
                Arrays.copyOf(archive, archive.length - 22));
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(truncated).header("cid", TARGET)
                        .param("key", KEY).param("check", "false"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMPANY_BACKUP_FILE_INVALID"));
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(plain)) {
            ZipParameters entry = new ZipParameters();
            entry.setFileNameInZip("manifest.json");
            zip.putNextEntry(entry);
            zip.write(unzip(archive).get("manifest.json").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        MockMultipartFile unencrypted = new MockMultipartFile("file", "backup.zip", "application/zip",
                plain.toByteArray());
        mvc.perform(multipart("/migrate-data/company-backup/restore").file(unencrypted).header("cid", TARGET)
                        .param("key", KEY).param("check", "false"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("ZIP phải là file backup được export với mật khẩu AES-256."));
        assertOldTarget();
    }

    @Test
    void verifiesAuthenticationTagOfEveryEntryIncludingEmptyTables() throws Exception {
        jdbc.execute("CREATE TABLE scm_inv_service.empty_table (company_id bigint NOT NULL)");
        Path path = service.exportCompany(SOURCE, TARGET, KEY);
        try (ZipFile zip = new ZipFile(path.toFile(), KEY.toCharArray())) {
            byte[] archive = Files.readAllBytes(path);
            assertThat(unzip(archive)).doesNotContainKey("empty_table.sql");
            assertThat(service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, true))
                    .containsEntry("totalTables", 3).containsEntry("applied", false);
            for (String name : List.of("child.sql")) {
                FileHeader entry = zip.getFileHeader(name);
                int header = Math.toIntExact(entry.getOffsetLocalHeader());
                ByteBuffer bytes = ByteBuffer.wrap(archive.clone()).order(ByteOrder.LITTLE_ENDIAN);
                int nameLength = Short.toUnsignedInt(bytes.getShort(header + 26));
                int extraLength = Short.toUnsignedInt(bytes.getShort(header + 28));
                int tagEnd = Math.toIntExact(header + 30 + nameLength + extraLength + entry.getCompressedSize());
                bytes.put(tagEnd - 1, (byte) (bytes.get(tagEnd - 1) ^ 1));
                assertThatThrownBy(() -> service.restoreCompany(
                        TARGET, new ByteArrayInputStream(bytes.array()), KEY, false))
                        .isInstanceOf(IOException.class).hasMessageContaining("aes verification failed");
                assertOldTarget();
            }
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test
    void restoreCreatesMissingTableAndColumnInsideTheSameCheckOrApplyTransaction() throws Exception {
        byte[] archive = export(TARGET);
        jdbc.execute("ALTER TABLE scm_inv_service.parent DROP COLUMN label");
        jdbc.execute("DROP TABLE scm_inv_service.child");

        Map<String, Object> checked = service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, true);
        assertThat(checked).containsEntry("applied", false);
        assertThatThrownBy(() -> jdbc.queryForObject("SELECT label FROM scm_inv_service.parent LIMIT 1", String.class))
                .isInstanceOf(Exception.class);
        assertThat(jdbc.queryForObject("SELECT to_regclass('scm_inv_service.child')", String.class)).isNull();

        service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, false);
        assertThat(jdbc.queryForObject("SELECT label FROM scm_inv_service.parent WHERE company_id=?", String.class,
                TARGET)).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scm_inv_service.child WHERE company_id=?", Long.class,
                TARGET)).isEqualTo(1L);
        // Restore dữ liệu không dựng lại index/PK đã mất cùng bảng; giữ index do schema đích quản lý.
        assertThat(jdbc.queryForObject("SELECT to_regclass('scm_inv_service.child_pkey')", String.class))
                .isNull();
    }

    @Test
    void restoreKeepsAdditionalDestinationColumnsAndOtherCompanyData() throws Exception {
        byte[] archive = export(TARGET);
        jdbc.execute("ALTER TABLE scm_inv_service.parent ADD COLUMN destination_note text");
        jdbc.update("UPDATE scm_inv_service.parent SET destination_note='keep other company' WHERE company_id=2000");

        assertThat(service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, true))
                .containsEntry("applied", false);
        assertOldTarget();
        assertThat(service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, false))
                .containsEntry("applied", true);
        assertThat(jdbc.queryForObject("SELECT destination_note FROM scm_inv_service.parent WHERE company_id=2000",
                String.class)).isEqualTo("keep other company");
        assertThat(jdbc.queryForObject("SELECT label FROM scm_inv_service.parent WHERE company_id=?",
                String.class, TARGET)).isEqualTo(original);
    }

    @Test
    void roundTrips96TablesAndComparesEveryRowAcrossCompanies() throws Exception {
        jdbc.execute("""
                DO $fixture$
                DECLARE
                    table_no int;
                    table_name text;
                    parent_name text;
                BEGIN
                    FOR table_no IN REVERSE 93..1 LOOP
                        table_name := 'backup_scale_' || lpad(table_no::text, 3, '0');
                        EXECUTE format('CREATE TABLE scm_inv_service.%I (
                            company_id bigint NOT NULL, id int NOT NULL, parent_id int, label text,
                            label_len int GENERATED ALWAYS AS (length(label)) STORED,
                            PRIMARY KEY (company_id,id))', table_name);
                        IF table_no < 90 THEN
                            parent_name := 'backup_scale_' || lpad((table_no + 1)::text, 3, '0');
                            EXECUTE format('ALTER TABLE scm_inv_service.%I ADD FOREIGN KEY (company_id,parent_id)
                                REFERENCES scm_inv_service.%I(company_id,id)', table_name, parent_name);
                        END IF;
                        IF table_no <= 90 THEN
                            EXECUTE format('INSERT INTO scm_inv_service.%I (company_id,id,parent_id,label)
                                SELECT 8399534749773824, n, n, $1 || md5(n::text)
                                FROM generate_series(1,600) n', table_name) USING table_name;
                        END IF;
                        EXECUTE format('INSERT INTO scm_inv_service.%I (company_id,id,parent_id,label)
                            VALUES (1997,1,1,''old target''),(2000,1,1,''other company'')', table_name);
                    END LOOP;
                END
                $fixture$;
                """);
        List<String> tables = jdbc.queryForList("""
                SELECT relname FROM pg_class WHERE relnamespace='scm_inv_service'::regnamespace
                    AND (relname ~ '^backup_scale_[0-9]{3}$' OR relname IN ('parent','child','partitioned'))
                    AND relkind IN ('r','p')
                ORDER BY relname
                """, String.class);
        assertThat(tables).hasSize(96);
        Map<String, TableSnapshot> source = snapshots(tables, SOURCE);
        Map<String, TableSnapshot> oldTarget = snapshots(tables, TARGET);
        Map<String, TableSnapshot> otherCompany = snapshots(tables, 2000L);
        byte[] archive = export(TARGET);

        // Chỉ khác kiểu cột đã có trong backup mới là schema không tương thích;
        // cột dư ở đích được giữ theo contract restore, không dùng nó làm fixture lỗi.
        jdbc.execute("ALTER TABLE scm_inv_service.parent ALTER COLUMN label TYPE varchar(200)");
        assertThatThrownBy(() -> service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, false))
                .hasMessageContaining("parent", "khác schema đích", "Chưa xóa dữ liệu");
        jdbc.execute("ALTER TABLE scm_inv_service.parent ALTER COLUMN label TYPE text");
        assertThat(snapshots(tables, TARGET)).isEqualTo(oldTarget);

        Map<String, Object> checked = service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, true);
        assertThat(checked).containsEntry("totalTables", 93).containsEntry("totalRows", 54_003L)
                .containsEntry("applied", false);
        assertThat(snapshots(tables, TARGET)).isEqualTo(oldTarget);

        Map<String, Object> restored = service.restoreCompany(TARGET, new ByteArrayInputStream(archive), KEY, false);
        assertThat(restored).containsEntry("totalTables", 93).containsEntry("totalRows", 54_003L)
                .containsEntry("applied", true);
        assertThat(snapshots(tables, TARGET)).isEqualTo(source);
        assertThat(snapshots(tables, SOURCE)).isEqualTo(source);
        assertThat(snapshots(tables, 2000L)).isEqualTo(otherCompany);
    }

    private Map<String, TableSnapshot> snapshots(List<String> tables, long cid) {
        Map<String, TableSnapshot> result = new LinkedHashMap<>();
        for (String table : tables) {
            String qualified = CompanyBackupArchive.qualifiedName(SCHEMA, table);
            result.put(table, jdbc.queryForObject("""
                            SELECT count(*), md5(jsonb_agg(to_jsonb(t) - 'company_id' ORDER BY id)::text)
                            FROM %s t WHERE company_id=?
                            """.formatted(qualified), (row, index) -> new TableSnapshot(row.getLong(1), row.getString(2)),
                    cid));
        }
        return result;
    }

    private record TableSnapshot(long rows, String digest) {
    }

    private void assertOldTarget() {
        assertThat(jdbc.queryForObject("SELECT label FROM scm_inv_service.parent WHERE company_id=?", String.class,
                TARGET))
                .isEqualTo("old");
        assertThat(jdbc.queryForList("SELECT id FROM scm_inv_service.child WHERE company_id=?", Long.class, TARGET))
                .isEqualTo(List.of(50L));
    }

    private byte[] export(long company) throws Exception {
        Path file = service.exportCompany(SOURCE, company, KEY);
        try {
            return Files.readAllBytes(file);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static Map<String, String> unzip(byte[] data) throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data), KEY.toCharArray())) {
            LocalFileHeader entry;
            while ((entry = zip.getNextEntry()) != null) {
                assertThat(entry.getEncryptionMethod()).isEqualTo(EncryptionMethod.AES);
                assertThat(entry.getAesExtraDataRecord().getAesKeyStrength()).isEqualTo(
                        AesKeyStrength.KEY_STRENGTH_256);
                entries.put(entry.getFileName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }

    private void restore(Map<String, String> entries) throws Exception {
        restore(entries, false);
    }

    private void restore(Map<String, String> entries, boolean check) throws Exception {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(file, KEY.toCharArray())) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(CompanyBackupArchive.encryptedEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        try (InputStream input = new ByteArrayInputStream(file.toByteArray())) {
            service.restoreCompany(TARGET, input, KEY, check);
        }
    }
}

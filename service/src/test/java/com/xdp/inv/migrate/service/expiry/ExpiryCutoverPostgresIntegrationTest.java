package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverResponse;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SQL/lock/transaction thật của API mới trên PostgreSQL riêng, có guard database + data_directory. */
@EnabledIfEnvironmentVariable(named = "EXPIRY_POSTGRES_TEST", matches = "true")
class ExpiryCutoverPostgresIntegrationTest {

    private DriverManagerDataSource source;
    private NamedParameterJdbcTemplate jdbc;
    private String schema;
    private ExpiryCutoverMigrationService service;

    @BeforeEach
    void setup() throws Exception {
        String url = System.getenv("EXPIRY_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").contains("/scm_expiry_it");
        source = new DriverManagerDataSource(url, System.getenv("EXPIRY_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
                ResultSet rows = sql.executeQuery("SELECT current_database(), current_setting('data_directory')")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).isEqualTo("scm_expiry_it");
            assertThat(Path.of(rows.getString(2)).toRealPath())
                    .isEqualTo(Path.of(System.getenv("EXPIRY_TEST_DATA_DIRECTORY")).toRealPath());
        }
        jdbc = new NamedParameterJdbcTemplate(source);
        schema = "expiry_api_" + UUID.randomUUID().toString().replace("-", "");
        execute("CREATE SCHEMA " + schema);
        execute("CREATE TABLE " + schema + ".item(id BIGINT PRIMARY KEY,company_id BIGINT NOT NULL,shelf_life INTEGER,"
                + "version BIGINT DEFAULT 0,modified_date TIMESTAMPTZ)");
        execute("CREATE TABLE " + schema + ".inv_header(id BIGINT PRIMARY KEY,company_id BIGINT,transaction TEXT,"
                + "status INTEGER,ref_type TEXT,trans_date TIMESTAMPTZ)");
        execute("CREATE TABLE " + schema + ".inv_transaction(id BIGINT PRIMARY KEY,company_id BIGINT,inv_header_id BIGINT,"
                + "item_id BIGINT,data TEXT,use_manual_lot BOOLEAN,lot_id BIGINT,quantity NUMERIC,version BIGINT DEFAULT 0)");
        execute("CREATE TABLE " + schema + ".lot_master(id BIGINT PRIMARY KEY,expired_date TIMESTAMPTZ)");
        execute("CREATE TABLE " + schema + ".lot_catalog(id BIGINT PRIMARY KEY,manufactured_at TIMESTAMPTZ,expired_at TIMESTAMPTZ)");
        execute(resource("/db/migration/V20261012_01__add_item_expiry_policy_and_receipt_dates.sql"));
        execute("ALTER TABLE " + schema + ".item ALTER COLUMN expiry_managed DROP NOT NULL");
        execute(resource("/db/migration/V20261014_03__allow_null_item_expiry_policy_version.sql"));
        execute(resource("/db/migration/V20261014_04__enforce_item_expiry_cutover.sql"));
        execute(resource("/db/migration/V20261015_02__index_expiry_cutover_transaction_cursor.sql"));
        service = proxied(new ExpiryCutoverRepository(jdbc, schema));
    }

    @AfterEach
    void cleanup() {
        if (schema != null && jdbc != null) execute("DROP SCHEMA " + schema + " CASCADE");
    }

    @Test
    void keysetHandlesLargeBatchesAndRetryPreservesTenantDraftApprovedAndManualLotDates() {
        execute("INSERT INTO " + schema + ".item(id,company_id,shelf_life,expiry_managed,expiry_policy_version)"
                + " SELECT n,137,999,NULL,NULL FROM GENERATE_SERIES(1,2501) n");
        execute("INSERT INTO " + schema + ".item(id,company_id,expiry_managed,expiry_policy_version) VALUES(9999,138,NULL,NULL)");
        execute("INSERT INTO " + schema + ".inv_header VALUES(100,137,'GR',2,NULL,NULL),"
                + "(101,137,'GR',1,NULL,NULL),(102,137,'GR',5,NULL,NULL),(103,138,'GR',2,NULL,NULL)");
        execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,data,use_manual_lot,lot_id,"
                + "quantity,manufactured_at,expired_at) SELECT n,137,100,n,'{\"serialPolicy\":{\"required\":true},"
                + "\"manual\":{\"catalogId\":123}}',TRUE,999,10,'2026-10-01T00:00:00+07:00',"
                + "'2026-11-01T00:00:00+07:00' FROM GENERATE_SERIES(1,2501) n");
        execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,data)"
                + " VALUES(3000,137,101,999999,'not-json'),(3001,137,102,1,'not-json'),"
                + "(3002,138,103,9999,NULL)");
        execute("INSERT INTO " + schema + ".lot_master VALUES(999,'2026-11-01T00:00:00+07:00','2026-10-01T00:00:00+07:00')");
        String lotsBefore = fingerprint("lot_master");
        String headersBefore = fingerprint("inv_header");
        String allBefore = fingerprint("inv_transaction");
        ExpiryCutoverRequest check = request(true);
        ExpiryCutoverResponse preview = sync(check);
        assertThat(preview.getScannedItems()).isEqualTo(1000);
        assertThat(preview.getActions()).containsEntry("ITEM:CREATE_CURRENT_HISTORY", 1000);
        assertThat(preview.getUpdatedItems()).isZero();
        assertThat(fingerprint("inv_transaction")).isEqualTo(allBefore);

        ExpiryCutoverRequest write = request(false);
        write.setItemThroughId(preview.getItemThroughId());
        write.setTransactionThroughId(preview.getTransactionThroughId());
        int pages = 0;
        int changed = 0;
        ExpiryCutoverResponse result;
        do {
            result = sync(write);
            assertThat(result.isBlocked()).isFalse();
            changed += result.getUpdatedSnapshots();
            write.setItemAfterId(result.getNextItemAfterId());
            write.setTransactionAfterId(result.getNextTransactionAfterId());
            pages++;
            assertThat(pages).isLessThanOrEqualTo(4);
        } while (!result.isCompleted());
        assertThat(pages).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_catalog.pg_indexes WHERE schemaname=:schema"
                + " AND indexname='inv_transaction_idx_company_id_id' AND indexdef LIKE '%(company_id, id)%'",
                Map.of("schema", schema), Long.class)).isEqualTo(1);
        assertThat(changed).isEqualTo(2501);
        assertThat(count("item WHERE company_id=137 AND expiry_managed=FALSE AND expiry_policy_version=1"
                + " AND shelf_life=999 AND version=0 AND modified_date IS NULL")).isEqualTo(2501);
        assertThat(count("item_expiry_policy_history WHERE company_id=137")).isEqualTo(2501);
        assertThat(count("item WHERE company_id=138 AND expiry_managed IS NULL AND expiry_policy_version IS NULL")).isEqualTo(1);
        assertThat(count("inv_transaction WHERE company_id=137 AND inv_header_id=100 AND use_manual_lot AND lot_id=999"
                + " AND quantity=10 AND version=0 AND manufactured_at='2026-10-01T00:00:00+07:00'"
                + " AND expired_at='2026-11-01T00:00:00+07:00' AND data::JSONB->'manual'->>'catalogId'='123'"
                + " AND data::JSONB->'serialPolicy'->>'required'='true'"
                + " AND data::JSONB->'expiryPolicy'->>'kind'='LEGACY_PRESERVED'"
                + " AND NOT JSONB_EXISTS_ANY(data::JSONB->'expiryPolicy', ARRAY['managed','method','days','policyVersion'])")).isEqualTo(2501);
        assertThat(count("inv_transaction WHERE id IN (3000,3001) AND data='not-json'")).isEqualTo(2);
        assertThat(fingerprint("lot_master")).isEqualTo(lotsBefore);
        assertThat(fingerprint("inv_header")).isEqualTo(headersBefore);
        String receiptsAfter = fingerprint("inv_transaction");
        ExpiryCutoverResponse retry = sync(request(false));
        assertThat(retry.getUpdatedItems() + retry.getInsertedHistories() + retry.getUpdatedSnapshots()).isZero();
        assertThat(fingerprint("inv_transaction")).isEqualTo(receiptsAfter);
    }

    @Test
    void malformedJsonAndInvalidConfigBlockWholeBatchWithoutAdvancingWriteCursor() {
        basicFixture();
        execute("UPDATE " + schema + ".item SET expiry_managed=TRUE WHERE id=11");
        execute("UPDATE " + schema + ".inv_transaction SET data='not-json' WHERE id=1001");
        String items = fingerprint("item");
        String receipts = fingerprint("inv_transaction");
        ExpiryCutoverRequest request = request(false);
        request.setIssueLimit(1);
        ExpiryCutoverResponse result = sync(request);
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.isCompleted()).isFalse();
        assertThat(result.getBlockedRows()).isEqualTo(2);
        assertThat(result.isIssuesTruncated()).isTrue();
        assertThat(result.getNextItemAfterId()).isZero();
        assertThat(result.getNextTransactionAfterId()).isZero();
        assertThat(result.getActions()).containsEntry("ITEM:BLOCK_INVALID_CONFIG", 1)
                .containsEntry("GR:BLOCK_INVALID_JSON", 1);
        assertThat(fingerprint("item")).isEqualTo(items);
        assertThat(fingerprint("inv_transaction")).isEqualTo(receipts);
        assertThat(count("item_expiry_policy_history")).isZero();
        execute("UPDATE " + schema + ".item SET expiry_managed=FALSE WHERE id=11");
        execute("UPDATE " + schema + ".inv_transaction SET data=NULL WHERE id=1001");
        assertThat(sync(request).getUpdatedSnapshots()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void restoresOnlyUniquePreCutoverHistoryAndKeepsValidHistoricalPolicyDespiteNewItemConfig(int snapshotSchema) {
        basicFixture();
        execute("UPDATE " + schema + ".item SET expiry_managed=TRUE,expiry_calculation_method='MANUAL',"
                + "expiry_policy_version=5 WHERE id=10");
        execute("INSERT INTO " + schema + ".item_expiry_policy_history(id,company_id,item_id,policy_version,"
                + "expiry_managed,expiry_calculation_method,source,reason) VALUES"
                + "(20,137,10,1,FALSE,NULL,'API',NULL),"
                + "(21,137,10,2,FALSE,NULL,'MIGRATION','ITEM_EXPIRY_CUTOVER_V1: current'),"
                + "(22,137,10,5,TRUE,'MANUAL','API',NULL)");
        execute("UPDATE " + schema + ".inv_transaction SET data='" + disabledSnapshot("null", snapshotSchema) + "' WHERE id=1000");
        ExpiryCutoverResponse result = sync(request(false));
        assertThat(result.isBlocked()).isFalse();
        assertThat(result.getActions()).containsEntry("GR:RESTORE_SNAPSHOT_VERSION", 1);
        String versionField = snapshotSchema == 3 ? "expiryPolicyVersion" : "policyVersion";
        String managedField = snapshotSchema == 3 ? "expiryManaged" : "managed";
        assertThat(count("inv_transaction WHERE id=1000 AND data::JSONB->'expiryPolicy'->>'" + versionField + "'='1'"
                + " AND data::JSONB->'expiryPolicy'->>'" + managedField + "'='false'")).isEqualTo(1);
        assertThat(sync(request(false)).getUpdatedSnapshots()).isZero();
        execute("INSERT INTO " + schema + ".item_expiry_policy_history(id,company_id,item_id,policy_version,"
                + "expiry_managed,source) VALUES(23,137,10,3,FALSE,'API')");
        execute("UPDATE " + schema + ".inv_transaction SET data='" + disabledSnapshot("null", snapshotSchema) + "' WHERE id=1000");
        assertThat(sync(request(false)).getActions()).containsEntry("GR:BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT", 1);
        execute("UPDATE " + schema + ".inv_transaction SET data='" + disabledSnapshot("1", snapshotSchema) + "' WHERE id=1000");
        assertThat(sync(request(false)).isBlocked()).isFalse();
    }

    @Test
    void writerFailureRollsBackItemsHistoryAndSnapshotsThroughTheActualTransactionalProxy() {
        basicFixture();
        ExpiryCutoverRepository failingWriter = new ExpiryCutoverRepository(jdbc, schema) {
            @Override public int updateSnapshots(long companyId, String plans) {
                super.updateSnapshots(companyId, plans);
                return 0;
            }
        };
        String items = fingerprint("item");
        String receipts = fingerprint("inv_transaction");
        assertThatThrownBy(() -> proxied(failingWriter).sync(RequestContext.of(137L, "test"), request(false)))
                .isInstanceOf(BusinessException.class);
        assertThat(fingerprint("item")).isEqualTo(items);
        assertThat(fingerprint("inv_transaction")).isEqualTo(receipts);
        assertThat(count("item_expiry_policy_history")).isZero();
    }

    @Test
    void advisoryLockRejectsConcurrentWriterAndApprovedRowsAreNeverLocked() throws Exception {
        basicFixture();
        execute("INSERT INTO " + schema + ".inv_header VALUES(200,137,'GR',1,NULL,NULL)");
        execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,data)"
                + " VALUES(2000,137,200,999999,'not-json')");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            sql.execute("SELECT PG_ADVISORY_XACT_LOCK(HASHTEXTEXTENDED('ITEM_EXPIRY_CUTOVER_V1:137',0))");
            assertThatThrownBy(() -> sync(request(false))).isInstanceOf(BusinessException.class);
            assertThat(sync(request(true)).getScannedItems()).isEqualTo(2);
            assertThat(count("item_expiry_policy_history")).isZero();
            connection.rollback();
            sql.execute("SELECT id FROM " + schema + ".inv_header WHERE id=200 FOR UPDATE");
            sql.execute("SELECT id FROM " + schema + ".inv_transaction WHERE id=2000 FOR UPDATE");
            assertThat(sync(request(false)).isBlocked()).isFalse();
            connection.rollback();
        }
        assertThat(count("inv_transaction WHERE id=2000 AND data='not-json'")).isEqualTo(1);
    }

    @Test
    void reportsOrphanHeadersButBlocksMissingItemsOnlyForGrPendingAndDraft() {
        basicFixture();
        execute("INSERT INTO " + schema + ".inv_header VALUES(200,137,'GR',5,NULL,NULL),"
                + "(201,138,'GR',2,NULL,NULL),(202,137,'GI',2,NULL,NULL),(203,137,'GR',2,'DOCUMENT-CANCEL',NULL)");
        execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,data) VALUES"
                + "(2000,137,200,999999,'not-json'),(2001,137,201,10,'not-json'),"
                + "(2002,137,999999,10,'not-json'),(2003,137,202,999999,'not-json'),"
                + "(2004,137,203,999999,'not-json')");
        ExpiryCutoverResponse result = sync(request(true));
        assertThat(result.getBlockedRows()).isEqualTo(1);
        assertThat(result.getWarningRows()).isEqualTo(2);
        assertThat(result.getActions()).containsEntry("GR:BLOCK_MISSING_ITEM", 1)
                .containsEntry("GR:REPORT_HEADER_REFERENCE", 2).containsEntry("GR:SKIP_OUT_OF_SCOPE", 2);
        execute("DELETE FROM " + schema + ".inv_transaction WHERE id=2000");
        assertThat(sync(request(false)).isBlocked()).isFalse();
        assertThat(count("inv_transaction WHERE id>=2001 AND data='not-json'")).isEqualTo(4);
    }

    @Test
    void detectsHistoryIdCollisionBeforeAnyWrite() {
        basicFixture();
        execute("INSERT INTO " + schema + ".item_expiry_policy_history(id,company_id,item_id,policy_version,"
                + "expiry_managed,source) VALUES(-10,138,9999,1,FALSE,'API')");
        ExpiryCutoverResponse result = sync(request(false));
        assertThat(result.getActions()).containsEntry("ITEM:BLOCK_HISTORY_ID_COLLISION", 1);
        assertThat(count("item WHERE company_id=137 AND expiry_managed IS NULL")).isEqualTo(2);
        assertThat(result.getUpdatedSnapshots()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void acceptsBlankLegacyDataAndPreservesExactExtendedNumbersWhenPatchingOnlyVersion(int snapshotSchema) {
        basicFixture();
        jdbc.update("UPDATE " + schema + ".inv_transaction SET data=:data WHERE id=1001",
                Map.of("data", "\t\n\r \u2003"));
        execute("INSERT INTO " + schema + ".item_expiry_policy_history(id,company_id,item_id,policy_version,"
                + "expiry_managed,source) VALUES(20,137,10,1,FALSE,'API')");
        String data = disabledSnapshot("null", snapshotSchema).replace("\"frozen\":true", "\"frozen\":true,"
                + "\"futureField\":12345678901234567890.12345678901234567890");
        jdbc.update("UPDATE " + schema + ".inv_transaction SET data=:data WHERE id=1000", Map.of("data", data));
        assertThat(sync(request(false)).getUpdatedSnapshots()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT data::JSONB->'expiryPolicy'->>'futureField' FROM " + schema
                + ".inv_transaction WHERE id=1000", Map.of(), String.class))
                .isEqualTo("12345678901234567890.12345678901234567890");
        assertThat(count("inv_transaction WHERE id=1001 AND data::JSONB->'expiryPolicy'->>'kind'='LEGACY_PRESERVED'"))
                .isEqualTo(1);
    }

    @Test
    void finalDdlRequiresAllCompaniesBackfilledAndKeepsPolicyVersionNullable() throws Exception {
        basicFixture();
        execute("INSERT INTO " + schema + ".item(id,company_id,expiry_managed,expiry_policy_version)"
                + " VALUES(99,138,NULL,NULL)");
        String ddl = resource("/db/manual/item-expiry-finalize-schema.sql").replace("scm_inv_service", schema);
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement()) {
            assertThatThrownBy(() -> sql.execute(ddl)).isInstanceOf(SQLException.class);
            sql.execute("ROLLBACK");
            assertThat(sync(request(false)).isBlocked()).isFalse();
            assertThatThrownBy(() -> sql.execute(ddl)).isInstanceOf(SQLException.class);
            sql.execute("ROLLBACK");
            assertThat(service.sync(RequestContext.of(138L, "test"), request(false)).isBlocked()).isFalse();
            sql.execute(ddl);
            sql.execute(ddl);
            assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns"
                    + " WHERE table_schema=:schema AND table_name='item' AND column_name='expiry_managed'",
                    Map.of("schema", schema), String.class)).isEqualTo("NO");
            assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns"
                    + " WHERE table_schema=:schema AND table_name='item' AND column_name='expiry_policy_version'",
                    Map.of("schema", schema), String.class)).isEqualTo("YES");
        }
    }

    private void basicFixture() {
        execute("INSERT INTO " + schema + ".item(id,company_id,expiry_managed,expiry_policy_version)"
                + " VALUES(10,137,NULL,NULL),(11,137,NULL,NULL)");
        execute("INSERT INTO " + schema + ".inv_header VALUES(100,137,'GR',2,NULL,NULL)");
        execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id)"
                + " VALUES(1000,137,100,10),(1001,137,100,11)");
    }

    @Test
    void schemaCheckIsReadOnlyAndPreparationAddsOnlyMissingExpirySchemaThenRetriesAsNoOp() {
        basicFixture();
        execute("DROP TABLE " + schema + ".item_expiry_policy_history");
        execute("ALTER TABLE " + schema + ".item DROP COLUMN expiry_managed, DROP COLUMN expiry_policy_version");
        execute("ALTER TABLE " + schema + ".inv_transaction DROP COLUMN manufactured_at");
        execute("ALTER TABLE " + schema + ".lot_master DROP COLUMN manufactured_at");
        execute("ALTER TABLE " + schema + ".lot_catalog DROP COLUMN manufactured_at, DROP COLUMN expired_at");
        execute("CREATE TABLE " + schema + ".migrate_lot_master(id BIGINT PRIMARY KEY,expired_date TIMESTAMPTZ)");
        execute("INSERT INTO " + schema + ".migrate_lot_master VALUES(99,'2026-10-31T00:00:00+07:00')");
        execute("DROP INDEX " + schema + ".inv_transaction_idx_company_id_id");
        String itemBefore = fingerprint("item");
        String transactionBefore = fingerprint("inv_transaction");

        ExpiryCutoverSchemaResponse preview = schema(true);
        assertThat(preview.isReady()).isFalse();
        assertThat(preview.isChanged()).isFalse();
        assertThat(preview.getIssues()).allMatch(issue -> issue.repairable());
        assertThat(fingerprint("item")).isEqualTo(itemBefore);
        assertThat(fingerprint("inv_transaction")).isEqualTo(transactionBefore);
        assertThat(sync(request(true)).isSchemaReady()).isFalse();
        assertThat(sync(request(false)).getUpdatedItems()).isZero();

        ExpiryCutoverSchemaResponse prepared = schema(false);
        assertThat(prepared.isReady()).isTrue();
        assertThat(prepared.isChanged()).isTrue();
        assertThat(prepared.getIssues()).isEmpty();
        assertThat(count("item WHERE expiry_managed IS NULL AND expiry_policy_version IS NULL")).isEqualTo(2);
        assertThat(count("item_expiry_policy_history")).isZero();
        assertThat(count("migrate_lot_master WHERE id=99 AND manufactured_at IS NULL"
                + " AND expired_date='2026-10-31T00:00:00+07:00'")).isEqualTo(1);
        assertThat(schema(false).isChanged()).isFalse();
        assertThat(sync(request(false)).getUpdatedItems()).isEqualTo(2);
        assertThat(count("item_expiry_policy_history")).isEqualTo(2);
        execute("INSERT INTO " + schema + ".item(id,company_id) VALUES(12,138)");
        assertThat(count("item WHERE id=12 AND expiry_managed=FALSE AND expiry_policy_version=1")).isEqualTo(1);
    }

    @Test
    void schemaPreflightBlocksWrongTypeBeforeAnyDdlOrDataWrite() {
        basicFixture();
        execute("ALTER TABLE " + schema + ".item ALTER COLUMN expiry_days TYPE TEXT");
        execute("ALTER TABLE " + schema + ".lot_master DROP COLUMN manufactured_at");
        String before = fingerprint("item");
        ExpiryCutoverSchemaResponse result = schema(false);
        assertThat(result.isBlocked()).isTrue();
        assertThat(result.isChanged()).isFalse();
        assertThat(result.getIssues()).anyMatch(issue -> issue.action().equals("INVALID_COLUMN_TYPE") && !issue.repairable());
        assertThat(fingerprint("item")).isEqualTo(before);
        assertThat(hasColumn("lot_master", "manufactured_at")).isFalse();
        assertThat(sync(request(false)).getScannedItems()).isZero();
    }

    @Test
    void schemaBlocksMissingCoreTablesAndPartialHistoryInsteadOfRecreatingThem() {
        execute("ALTER TABLE " + schema + ".item_expiry_policy_history DROP COLUMN reason");
        execute("DROP TABLE " + schema + ".lot_catalog");
        ExpiryCutoverSchemaResponse result = schema(false);
        assertThat(result.isChanged()).isFalse();
        assertThat(result.getIssues()).anyMatch(issue -> issue.action().equals("MISSING_CORE_TABLE") && !issue.repairable());
        assertThat(result.getIssues()).anyMatch(issue -> issue.table().equals("item_expiry_policy_history")
                && issue.object().equals("reason") && !issue.repairable());
    }

    @Test
    void schemaBlocksMissingHistoryUniqueIndexAndIndexNameOccupiedByAnotherObject() {
        execute("DROP INDEX " + schema + ".item_expiry_policy_history_uq_version");
        execute("DROP INDEX " + schema + ".inv_transaction_idx_company_id_id");
        execute("CREATE TABLE " + schema + ".inv_transaction_idx_company_id_id(id BIGINT)");
        ExpiryCutoverSchemaResponse result = schema(false);
        assertThat(result.isChanged()).isFalse();
        assertThat(result.getIssues()).anyMatch(issue -> issue.action().equals("MISSING_INDEX")
                && issue.table().equals("item_expiry_policy_history") && !issue.repairable());
        assertThat(result.getIssues()).anyMatch(issue -> issue.action().equals("INDEX_NAME_CONFLICT") && !issue.repairable());
    }

    @Test
    void schemaNeverDropsDateNotNullSilentlyAndAllowsNullableVersionAfterPreparation() {
        execute("ALTER TABLE " + schema + ".lot_catalog ALTER COLUMN expired_at SET NOT NULL");
        execute("ALTER TABLE " + schema + ".item ALTER COLUMN expiry_policy_version SET NOT NULL");
        assertThat(schema(false).getIssues()).anyMatch(issue -> issue.action().equals("UNEXPECTED_NOT_NULL") && !issue.repairable());
        execute("ALTER TABLE " + schema + ".lot_catalog ALTER COLUMN expired_at DROP NOT NULL");
        assertThat(schema(false).isChanged()).isTrue();
        execute("INSERT INTO " + schema + ".item(id,company_id,expiry_policy_version) VALUES(10,137,NULL)");
        assertThat(count("item WHERE id=10 AND expiry_policy_version IS NULL")).isEqualTo(1);
    }

    @Test
    void schemaDdlFailureRollsBackAllEarlierChangesThroughActualProxy() {
        execute("ALTER TABLE " + schema + ".item DROP COLUMN expiry_managed");
        execute("DROP TABLE " + schema + ".item_expiry_policy_history");
        ExpiryCutoverSchemaRepository failing = new ExpiryCutoverSchemaRepository(jdbc, schema) {
            @Override
            public void prepare() {
                super.prepare();
                throw new IllegalStateException("simulated failure after DDL");
            }
        };
        ExpiryCutoverSchemaRequest request = new ExpiryCutoverSchemaRequest();
        request.setCheck(false);
        request.setWritesPausedConfirmed(true);
        assertThatThrownBy(() -> proxiedSchema(failing).prepare(RequestContext.of(137L, "test"), request))
                .isInstanceOf(IllegalStateException.class);
        assertThat(hasColumn("item", "expiry_managed")).isFalse();
        assertThat(jdbc.queryForObject("SELECT TO_REGCLASS(:name)::TEXT",
                Map.of("name", schema + ".item_expiry_policy_history"), String.class)).isNull();
    }

    @Test
    void schemaPostflightFailureRollsBackPartialDdlInsteadOfReturningReady() {
        execute("ALTER TABLE " + schema + ".item DROP COLUMN expiry_managed");
        execute("ALTER TABLE " + schema + ".lot_catalog DROP COLUMN expired_at");
        ExpiryCutoverSchemaRepository partialDdl = new ExpiryCutoverSchemaRepository(jdbc, schema) {
            @Override
            public void prepare() {
                jdbc.getJdbcTemplate().execute("ALTER TABLE " + schema + ".item ADD COLUMN expiry_managed BOOLEAN");
            }
        };
        ExpiryCutoverSchemaRequest request = new ExpiryCutoverSchemaRequest();
        request.setCheck(false);
        request.setWritesPausedConfirmed(true);
        assertThatThrownBy(() -> proxiedSchema(partialDdl).prepare(RequestContext.of(137L, "test"), request))
                .isInstanceOf(BusinessException.class);
        assertThat(hasColumn("item", "expiry_managed")).isFalse();
        assertThat(hasColumn("lot_catalog", "expired_at")).isFalse();
    }

    @Test
    void schemaExclusiveLockAndBackfillSharedLockCannotOverlapButChecksRemainReadOnly() throws Exception {
        basicFixture();
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            String lock = "HASHTEXTEXTENDED('ITEM_EXPIRY_CUTOVER_V1:schema:" + schema + "',0)";
            sql.execute("SELECT PG_ADVISORY_XACT_LOCK(" + lock + ")");
            assertThatThrownBy(() -> sync(request(false))).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> schema(false)).isInstanceOf(BusinessException.class);
            assertThat(schema(true).isReady()).isTrue();
            assertThat(sync(request(true)).isSchemaReady()).isTrue();
            connection.rollback();
            sql.execute("SELECT PG_ADVISORY_XACT_LOCK_SHARED(" + lock + ")");
            assertThatThrownBy(() -> schema(false)).isInstanceOf(BusinessException.class);
            assertThat(sync(request(false)).isBlocked()).isFalse();
            connection.rollback();
        }
    }

    @Test
    void ddlLockTimeoutRollsBackColumnsAddedBeforeTheBlockedTable() throws Exception {
        execute("ALTER TABLE " + schema + ".item DROP COLUMN expiry_managed");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            sql.execute("LOCK TABLE " + schema + ".lot_catalog IN ROW EXCLUSIVE MODE");
            assertThatThrownBy(() -> schema(false)).isInstanceOf(DataAccessException.class)
                    .hasRootCauseInstanceOf(SQLException.class);
            connection.rollback();
        }
        assertThat(hasColumn("item", "expiry_managed")).isFalse();
        assertThat(schema(false).isReady()).isTrue();
    }

    private boolean hasColumn(String table, String column) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM information_schema.columns"
                + " WHERE table_schema=:schema AND table_name=:table AND column_name=:column)",
                Map.of("schema", schema, "table", table, "column", column), Boolean.class));
    }

    private ExpiryCutoverSchemaResponse schema(boolean check) {
        ExpiryCutoverSchemaRequest request = new ExpiryCutoverSchemaRequest();
        request.setCheck(check);
        request.setWritesPausedConfirmed(!check);
        return proxiedSchema(new ExpiryCutoverSchemaRepository(jdbc, schema))
                .prepare(RequestContext.of(137L, "test"), request);
    }

    private ExpiryCutoverSchemaService proxiedSchema(ExpiryCutoverSchemaRepository repository) {
        ProxyFactory proxy = new ProxyFactory(new ExpiryCutoverSchemaService(repository));
        proxy.setProxyTargetClass(true);
        TransactionInterceptor transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new DataSourceTransactionManager(source));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(transaction);
        return (ExpiryCutoverSchemaService) proxy.getProxy();
    }

    private ExpiryCutoverMigrationService proxied(ExpiryCutoverRepository repository) {
        ProxyFactory proxy = new ProxyFactory(new ExpiryCutoverMigrationService(repository, new ExpiryCutoverSchemaService(new ExpiryCutoverSchemaRepository(jdbc, schema))));
        proxy.setProxyTargetClass(true);
        TransactionInterceptor transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new DataSourceTransactionManager(source));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(transaction);
        return (ExpiryCutoverMigrationService) proxy.getProxy();
    }

    private ExpiryCutoverResponse sync(ExpiryCutoverRequest request) {
        return service.sync(RequestContext.of(137L, "expiry-test"), request);
    }

    private static ExpiryCutoverRequest request(boolean check) {
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        request.setCheck(check);
        request.setWritesPausedConfirmed(!check);
        return request;
    }

    private static String disabledSnapshot(String version) {
        return "{\"serialPolicy\":{\"required\":true},\"expiryPolicy\":{\"schemaVersion\":1,\"itemId\":10,"
                + "\"managed\":false,\"policyVersion\":" + version + ",\"timezone\":\"Asia/Ho_Chi_Minh\",\"frozen\":true}}";
    }

    private static String disabledSnapshot(String version, int schema) {
        String data = disabledSnapshot(version);
        if (schema == 1) {
            return data;
        }
        data = data.replace("\"schemaVersion\":1,", "\"schemaVersion\":" + schema
                + ",\"kind\":\"ITEM_POLICY\",\"transactionDate\":null,");
        return schema == 3 ? data.replace("\"managed\"", "\"expiryManaged\"")
                .replace("\"policyVersion\"", "\"expiryPolicyVersion\"") : data;
    }

    private void execute(String sql) {
        jdbc.getJdbcTemplate().execute(sql.replace("scm_inv_service", schema));
    }

    private long count(String tableAndFilter) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + schema + "." + tableAndFilter, Map.of(), Long.class);
    }

    private String fingerprint(String table) {
        return jdbc.queryForObject("SELECT MD5(COALESCE(JSONB_AGG(TO_JSONB(t) ORDER BY id),'[]'::JSONB)::TEXT)"
                + " FROM " + schema + "." + table + " t", Map.of(), String.class);
    }

    private static String resource(String path) throws Exception {
        try (InputStream stream = ExpiryCutoverPostgresIntegrationTest.class.getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

package com.xdp.inv.repository;

import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.service.ItemExpiryPolicyService;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import jakarta.persistence.Tuple;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.query.NativeQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * SQL/PostgreSQL thật trên database riêng có guard data_directory. DDL chỉ nằm
 * trong schema ngẫu nhiên/bảng TEMP; không dùng H2 hoặc database của ứng dụng.
 */
@EnabledIfEnvironmentVariable(named = "EXPIRY_POSTGRES_TEST", matches = "true")
class ItemExpiryPostgresIntegrationTest {

    private static final Pattern PARAMETER = Pattern.compile("(?<!:):([A-Za-z][A-Za-z0-9_]*)");

    private DriverManagerDataSource isolatedSource() throws Exception {
        String url = required("EXPIRY_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").contains("/scm_expiry_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, required("EXPIRY_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
                ResultSet rows = sql.executeQuery("SELECT current_database(), current_setting('data_directory')")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).isEqualTo("scm_expiry_it");
            assertThat(Path.of(rows.getString(2)).toRealPath())
                    .isEqualTo(Path.of(required("EXPIRY_TEST_DATA_DIRECTORY")).toRealPath());
        }
        return source;
    }

    @Test
    void nativeItemQueriesAndCountQueriesExecuteWithRealColumnsAndExpiryProjection() throws Exception {
        DriverManagerDataSource source = isolatedSource();
        String schema = "expiry_repo_" + UUID.randomUUID().toString().replace("-", "");
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(source);
        jdbc.getJdbcTemplate().execute("CREATE SCHEMA " + schema);
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.datasource", source)
                .applySetting("hibernate.default_schema", schema)
                .applySetting("hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class)
                .applySetting("hibernate.hbm2ddl.auto", "create-only")
                .applySetting("hibernate.hbm2ddl.halt_on_error", true)
                .build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> type : List.of(Item.class, ItemExchange.class, Category.class, Site.class,
                    Warehouse.class, WarehouseLocation.class, ItemWarehouse.class)) {
                metadata.addAnnotatedClass(type);
            }
            metadata.addAnnotatedClass(InvTransaction.class);
            metadata.addAnnotatedClass(LotMaster.class);
            metadata.addAnnotatedClass(ItemExpiryPolicyHistory.class);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory()) {
                assertThat(factory.isOpen()).isTrue();
                jdbc.getJdbcTemplate().execute("INSERT INTO " + schema
                        + ".category(id,company_id,code,name,item_type,account_id) VALUES"
                        + " (1,137,'TYPE','Type','item','156'),(2,137,'GROUP','Group','item','156')");
                jdbc.getJdbcTemplate().execute("INSERT INTO " + schema
                        + ".item(id,company_id,code,name,unit,status,goods_type_id,goods_group_id,expiry_managed,"
                        + "expiry_calculation_method,expiry_days,expiry_policy_version,lot_managed,"
                        + "use_manual_lot,serial_required,serial_supplier_required) VALUES"
                        + " (10,137,'ITEM','Item','EA',1,1,2,true,'TRANSACTION_DATE',30,7,false,false,false,false),"
                        + " (11,138,'OTHER','Other','EA',1,1,2,false,NULL,NULL,1,false,false,false,false)");
                int queries = 0;
                int counts = 0;
                try (Session session = factory.openSession()) {
                    for (Method method : ItemRepo.class.getDeclaredMethods()) {
                        Query query = method.getAnnotation(Query.class);
                        if (query == null || !query.nativeQuery() || !query.value().contains("expiryManaged")) continue;
                        String sql = query.value().replace("{h-schema}", schema + ".");
                        NativeQuery<Tuple> nativeQuery = session.createNativeQuery(sql, Tuple.class);
                        bind(nativeQuery, parameters(sql));
                        List<Tuple> rows = nativeQuery.getResultList();
                        assertThat(rows).as(method.getName()).allSatisfy(row -> {
                            assertThat(row.get("expirymanaged")).isEqualTo(true);
                            assertThat(row.get("expirycalculationmethod")).isEqualTo("TRANSACTION_DATE");
                            assertThat(row.get("expirydays")).isEqualTo(30);
                            assertThat(row.get("expirypolicyversion")).isEqualTo(7L);
                        });
                        if (method.getName().equals("getItemWithInfoExchanges")) assertThat(rows).hasSize(1);
                        queries++;
                        if (!query.countQuery().isBlank()) {
                            String countSql = query.countQuery().replace("{h-schema}", schema + ".");
                            NativeQuery<Long> countQuery = session.createNativeQuery(countSql, Long.class);
                            bind(countQuery, parameters(countSql));
                            assertThat(countQuery.getSingleResult()).isNotNull();
                            counts++;
                        }
                    }
                }
                assertThat(queries).isGreaterThanOrEqualTo(9);
                assertThat(counts).isGreaterThanOrEqualTo(1);
                verifyMigrationBatchWrites(source, schema, jdbc);
                verifyNullableVersionAndHistoryQuery(factory, jdbc, schema);
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
            jdbc.getJdbcTemplate().execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    /** HQL chính từ repo chạy trên PostgreSQL, kiểm tra tenant/history và ghi lại Item null version. */
    private void verifyNullableVersionAndHistoryQuery(SessionFactory factory, NamedParameterJdbcTemplate jdbc,
            String schema) throws Exception {
        jdbc.getJdbcTemplate().execute("UPDATE " + schema + ".item SET expiry_policy_version=NULL,version=0 WHERE id=10");
        jdbc.getJdbcTemplate().execute("CREATE UNIQUE INDEX ON " + schema
                + ".item_expiry_policy_history(company_id,item_id,policy_version)");
        jdbc.getJdbcTemplate().execute("INSERT INTO " + schema
                + ".item_expiry_policy_history(id,company_id,item_id,policy_version,expiry_managed,"
                + "expiry_calculation_method,expiry_days,source,status) VALUES"
                + " (1,137,10,1,false,NULL,NULL,'API',1),"
                + " (2,137,10,7,true,'TRANSACTION_DATE',30,'API',0),"
                + " (3,138,10,99,false,NULL,NULL,'API',1)");
        String hql = ItemExpiryPolicyHistoryRepo.class.getMethod("findLatestPolicies", Long.class, Set.class)
                .getAnnotation(Query.class).value();
        try (Session session = factory.openSession()) {
            session.beginTransaction();
            List<ItemExpiryPolicyHistory> latest = session.createQuery(hql, ItemExpiryPolicyHistory.class)
                    .setParameter("companyId", 137L).setParameter("itemIds", Set.of(10L)).getResultList();
            assertThat(latest).hasSize(1);
            assertThat(latest.getFirst().getPolicyVersion()).isEqualTo(7L);
            Item item = session.find(Item.class, 10L);
            assertThat(item.getExpiryPolicyVersion()).isNull();
            ItemExpiryPolicyHistoryRepo historyRepo = mock(ItemExpiryPolicyHistoryRepo.class);
            when(historyRepo.findLatestPolicies(137L, Set.of(10L))).thenReturn(latest);
            ItemExpiryPolicyService policy = new ItemExpiryPolicyService(historyRepo);
            RequestContext context = RequestContext.of(137L, "postgres-test");
            assertThat(policy.restoreMissingVersions(context, List.of(item))).isEmpty();
            assertThat(policy.apply(item, ItemRequest.builder().expiryManaged(true)
                    .expiryCalculationMethod("TRANSACTION_DATE").expiryDays(60).build(), false)).isTrue();
            session.persist(policy.snapshot(context, item, "API"));
            session.getTransaction().commit();
        }
        assertThat(jdbc.queryForObject("SELECT expiry_policy_version FROM " + schema + ".item WHERE id=10",
                Map.of(), Long.class)).isEqualTo(8L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + schema
                + ".item_expiry_policy_history WHERE company_id=137 AND item_id=10 AND policy_version=8",
                Map.of(), Long.class)).isEqualTo(1L);
    }

    /** Thực thi chính SQL/binder batch của migrate, chỉ thay schema và các biên API không được gọi. */
    private void verifyMigrationBatchWrites(DataSource source, String schema, NamedParameterJdbcTemplate jdbc)
            throws Exception {
        jdbc.getJdbcTemplate().execute("ALTER TABLE " + schema
                + ".inv_transaction ALTER COLUMN use_manual_lot SET DEFAULT FALSE");
        NamedParameterJdbcTemplate migrationJdbc = new NamedParameterJdbcTemplate(source) {
            @Override
            public int[] batchUpdate(String sql, SqlParameterSource[] rows) {
                return super.batchUpdate(sql.replace("scm_inv_service.", schema + "."), rows);
            }
        };
        GrPoMigrationService migration = new GrPoMigrationService(migrationJdbc, null, null, null, null, null, null);
        Class<?>[] argumentTypes = Collections.nCopies(15, List.class).toArray(Class<?>[]::new);
        Method writer = GrPoMigrationService.class.getDeclaredMethod("executeBatchWrites", argumentTypes);
        writer.setAccessible(true);
        Instant manufacture = Instant.parse("2026-10-01T05:00:00Z");
        Instant expiry = Instant.parse("2026-10-31T17:00:00Z");
        MapSqlParameterSource managed = migrationRow(100L, manufacture, expiry);
        MapSqlParameterSource unmanaged = migrationRow(101L, null, null);
        Object[] arguments = Collections.nCopies(15, List.of()).toArray();
        arguments[1] = List.of(managed, unmanaged);
        arguments[8] = List.of(managed, unmanaged);
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        transaction.executeWithoutResult(status -> {
            try {
                writer.invoke(migration, arguments);
            } catch (InvocationTargetException exception) {
                throw new IllegalStateException("SQL migrate thất bại", exception.getCause());
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException(exception);
            }
        });
        for (String table : List.of("inv_transaction", "lot_master")) {
            String expiryColumn = "lot_master".equals(table) ? "expired_date" : "expired_at";
            assertThat(jdbc.queryForObject("SELECT manufactured_at FROM " + schema + "." + table
                    + " WHERE id=100", Map.of(), Timestamp.class).toInstant()).isEqualTo(manufacture);
            assertThat(jdbc.queryForObject("SELECT " + expiryColumn + " FROM " + schema + "." + table
                    + " WHERE id=100", Map.of(), Timestamp.class).toInstant()).isEqualTo(expiry);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + schema + "." + table
                    + " WHERE id=101 AND manufactured_at IS NULL AND " + expiryColumn + " IS NULL",
                    Map.of(), Long.class)).isEqualTo(1L);
        }
        assertThat(jdbc.queryForObject("SELECT data::JSONB->'expiryPolicy'->>'kind' FROM " + schema
                + ".inv_transaction WHERE id=100", Map.of(), String.class)).isEqualTo("ITEM_POLICY");
    }

    private MapSqlParameterSource migrationRow(long id, Instant manufacture, Instant expiry) {
        MapSqlParameterSource row = new MapSqlParameterSource();
        for (String field : List.of("id", "invHeaderId", "invTransactionId", "itemId", "siteId", "warehouseId",
                "refId", "lotId", "coaId", "sobId", "index", "version")) row.addValue(field, id);
        for (String field : List.of("quantity", "baseQuantity", "unitCost", "totalAmount", "standardCost", "available"))
            row.addValue(field, BigDecimal.ONE);
        for (String field : List.of("createBy", "updateBy", "pricingMethod", "refCode", "refHeaderCode", "unit",
                "unitBase", "debit", "credit", "description", "code", "transCode", "transType", "type"))
            row.addValue(field, "TEST-" + id);
        for (String field : List.of("createDate", "modifiedDate", "receiverDate"))
            row.addValue(field, Instant.parse("2026-10-10T05:00:00Z"));
        row.addValue("companyId", 137L).addValue("status", 1).addValue("locationId", null)
                .addValue("locationType", "warehouse").addValue("manufacturedAt", manufacture)
                .addValue("expiredAt", expiry).addValue("expiredDate", expiry)
                .addValue("data", "{\"expiryPolicy\":{\"kind\":\"ITEM_POLICY\"}}");
        return row;
    }

    private void bind(NativeQuery<?> query, MapSqlParameterSource params) {
        params.getValues().forEach((name, value) -> {
            if (value instanceof List<?> values) query.setParameterList(name, values);
            else query.setParameter(name, value);
        });
    }

    private MapSqlParameterSource parameters(String sql) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        Matcher matcher = PARAMETER.matcher(sql);
        while (matcher.find()) {
            String name = matcher.group(1);
            Object value = switch (name) {
                case "cid", "companyId" -> 137L;
                case "keyword", "itemCode", "warehouseCode", "goodsGroupCode" -> "#";
                case "itemTypes", "ignoreItemTypes", "siteCodes", "warehouseCodes", "itemCodes", "units",
                        "pricingMethods", "accountIds" -> List.of("#");
                case "itemIds", "siteIds", "warehouseIds", "goodsTypeIds", "goodsGroupIds",
                        "goodsOriginIds", "goodsPropertyIds" -> List.of(-1L);
                case "id" -> 10L;
                case "siteId", "warehouseId", "locationId", "goodsGroupId" -> -1L;
                default -> throw new AssertionError("Chưa khai báo parameter test: " + name);
            };
            params.addValue(name, value);
        }
        return params;
    }

    @Test
    void forwardFlywayRejectsUnconvertedDataAndEnforcesEffectiveDefaultsWithoutChangingLotDates() throws Exception {
        try (Connection connection = isolatedSource().getConnection(); Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                sql.execute("CREATE TEMP TABLE item(id BIGINT,company_id BIGINT,expiry_managed BOOLEAN,"
                        + "expiry_calculation_method TEXT,expiry_days INTEGER,expiry_policy_version BIGINT)");
                sql.execute("CREATE TEMP TABLE item_expiry_policy_history(company_id BIGINT,item_id BIGINT,"
                        + "policy_version BIGINT,expiry_managed BOOLEAN,expiry_calculation_method TEXT,expiry_days INTEGER)");
                sql.execute("CREATE TEMP TABLE inv_header(id BIGINT,company_id BIGINT,transaction TEXT,status INTEGER,"
                        + "ref_type TEXT,trans_date TIMESTAMPTZ)");
                sql.execute("CREATE TEMP TABLE inv_transaction(item_id BIGINT,company_id BIGINT,inv_header_id BIGINT,"
                        + "manufactured_at TIMESTAMPTZ,expired_at TIMESTAMPTZ,data TEXT)");
                sql.execute("CREATE TEMP TABLE lot_master_v2(id BIGINT,expired_date TIMESTAMPTZ)");
                sql.execute("INSERT INTO pg_temp.item VALUES(10,137,NULL,NULL,NULL,NULL)");
                String migration = migration();
                assertBlocked(connection, sql, migration);
                sql.execute("UPDATE pg_temp.item SET expiry_managed=FALSE,expiry_policy_version=1");
                assertBlocked(connection, sql, migration);
                sql.execute("INSERT INTO pg_temp.item_expiry_policy_history VALUES(137,10,1,FALSE,NULL,NULL)");
                sql.execute("INSERT INTO pg_temp.inv_header VALUES(100,137,'GR',2,NULL,'2026-10-10T05:00:00Z')");
                sql.execute("INSERT INTO pg_temp.inv_transaction VALUES(10,137,100,NULL,NULL,NULL)");
                assertBlocked(connection, sql, migration);
                sql.execute("UPDATE pg_temp.inv_transaction SET data='{\"expiryPolicy\":{\"schemaVersion\":2,"
                        + "\"kind\":\"LEGACY_PRESERVED\",\"itemId\":10,\"frozen\":true,"
                        + "\"timezone\":\"Asia/Ho_Chi_Minh\",\"migrationId\":\"ITEM_EXPIRY_CUTOVER_V1\"}}'");
                sql.execute(migration);
                assertThat(scalar(sql, "SELECT COUNT(*) FROM pg_temp.inv_transaction WHERE expired_at IS NULL"))
                        .isEqualTo(1);
                assertThat(scalar(sql, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema LIKE 'pg_temp_%'"
                        + " AND table_name='item' AND column_name IN ('expiry_managed','expiry_policy_version')"
                        + " AND is_nullable='NO'" )).isEqualTo(1);
                sql.execute("INSERT INTO pg_temp.item(id,company_id) VALUES(11,137)");
                assertThat(scalar(sql, "SELECT COUNT(*) FROM pg_temp.item WHERE id=11 AND expiry_managed=FALSE"
                        + " AND expiry_policy_version=1")).isEqualTo(1);
                sql.execute("DELETE FROM pg_temp.item WHERE id=11");
                sql.execute("UPDATE pg_temp.item SET expiry_policy_version=NULL WHERE id=10");
                sql.execute("DELETE FROM pg_temp.item_expiry_policy_history WHERE item_id=10");
                sql.execute(migration);
                assertThat(scalar(sql, "SELECT COUNT(*) FROM pg_temp.item WHERE id=10 AND expiry_policy_version IS NULL"))
                        .isEqualTo(1);
                sql.execute("UPDATE pg_temp.item SET expiry_policy_version=0 WHERE id=10");
                assertBlocked(connection, sql, migration);
                sql.execute("UPDATE pg_temp.item SET expiry_policy_version=NULL WHERE id=10");
                sql.execute("UPDATE pg_temp.inv_transaction SET data='{\"expiryPolicy\":{\"schemaVersion\":2,"
                        + "\"kind\":\"ITEM_POLICY\",\"itemId\":10,\"managed\":true,\"policyVersion\":1,"
                        + "\"method\":\"TRANSACTION_DATE\",\"days\":30,\"frozen\":true,"
                        + "\"timezone\":\"Asia/Ho_Chi_Minh\",\"transactionDate\":\"2026-10-10T05:00:00Z\"}}',"
                        + "expired_at='2026-11-09T17:00:00Z'");
                sql.execute(migration);
                sql.execute("UPDATE pg_temp.inv_transaction SET expired_at=expired_at+INTERVAL '1 day'");
                assertBlocked(connection, sql, migration);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void snapshotWriterUsesCallerTransactionAndRollsBackWholeBatchOnMissingOrWrongTenantRow() throws Exception {
        DriverManagerDataSource source = isolatedSource();
        String schema = "expiry_writer_" + UUID.randomUUID().toString().replace("-", "");
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(source);
        jdbc.getJdbcTemplate().execute("CREATE SCHEMA " + schema);
        try {
            jdbc.getJdbcTemplate().execute("CREATE TABLE " + schema + ".inv_transaction(id BIGINT PRIMARY KEY,"
                    + "company_id BIGINT,manufactured_at TIMESTAMPTZ,expired_at TIMESTAMPTZ,data TEXT,"
                    + "update_by TEXT,modified_date TIMESTAMPTZ,version BIGINT)");
            jdbc.getJdbcTemplate().execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,version)"
                    + " VALUES(10,137,0),(11,138,0)");
            InvTransactionCustomRepo repo = new InvTransactionCustomRepo() {
                @Override public String getDBSchema() { return schema; }
                @Override public DataSource getDataSource(RequestContext context) { return source; }
            };
            RequestContext context = RequestContext.of(137L, "expiry-test");
            Instant expiry = Instant.parse("2026-11-09T17:00:00Z");
            InvTransactionDTO first = InvTransactionDTO.builder().id(10L).expiredAt(expiry)
                    .data(Map.of("expiryPolicy", Map.of("kind", "ITEM_POLICY"))).build();
            InvTransactionDTO wrongTenant = InvTransactionDTO.builder().id(11L).expiredAt(expiry).build();
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
            assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
                    repo.updateExpirySnapshots(context, List.of(first, wrongTenant))))
                    .isInstanceOf(BusinessException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + schema
                    + ".inv_transaction WHERE expired_at IS NULL AND version=0", Map.of(), Long.class)).isEqualTo(2);
            transaction.executeWithoutResult(status -> repo.updateExpirySnapshots(context, List.of(first)));
            assertThat(jdbc.queryForObject("SELECT expired_at FROM " + schema + ".inv_transaction WHERE id=10",
                    Map.of(), Timestamp.class).toInstant()).isEqualTo(expiry);
            assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".inv_transaction WHERE id=10",
                    Map.of(), Long.class)).isEqualTo(1);
        } finally {
            jdbc.getJdbcTemplate().execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    private static void assertBlocked(Connection connection, Statement sql, String migration) throws Exception {
        Savepoint savepoint = connection.setSavepoint();
        assertThatThrownBy(() -> sql.execute(migration)).isInstanceOf(SQLException.class);
        connection.rollback(savepoint);
    }

    private static String migration() throws Exception {
        try (InputStream stream = ItemExpiryPostgresIntegrationTest.class.getResourceAsStream(
                "/db/migration/V20261014_04__enforce_item_expiry_cutover.sql")) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service.", "pg_temp.");
        }
    }

    private static long scalar(Statement sql, String query) throws Exception {
        try (ResultSet rows = sql.executeQuery(query)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        assertThat(value).as(name).isNotBlank();
        return value;
    }
}

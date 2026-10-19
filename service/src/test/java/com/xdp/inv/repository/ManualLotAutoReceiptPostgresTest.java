package com.xdp.inv.repository;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.custom.LotBindingCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.service.ManualLotReceiptResolver;
import com.xdp.inv.service.ManualLotReceiptResolver.ReceiptBatch;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

// Query/batch thật trên cluster tạm; không lấy cấu hình DB runtime hoặc dùng H2.
@EnabledIfEnvironmentVariable(named = "EXPIRY_POSTGRES_TEST", matches = "true")
class ManualLotAutoReceiptPostgresTest {

    private final Instant now = Instant.parse("2026-10-10T05:00:00Z");
    private final RequestContext context = RequestContext.builder().companyId(137L)
            .requester("expiry-test").requestTime(now).build();

    private final AtomicInteger codeSequence = new AtomicInteger();

    @Test
    void sourceLotsKeepTheirIdentityAndAllBatchWritersRollBackOnFailure() throws Exception {
        DriverManagerDataSource source = isolatedSource();
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(source);
        String schema = "auto_lot_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.getJdbcTemplate().execute("CREATE SCHEMA " + schema);
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.datasource", source)
                .applySetting("hibernate.default_schema", schema)
                .applySetting("hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class)
                .applySetting("hibernate.hbm2ddl.auto", "create-only")
                .applySetting("hibernate.hbm2ddl.halt_on_error", true).build();
        try (SessionFactory factory = new MetadataSources(registry).addAnnotatedClass(LotCatalog.class)
                .addAnnotatedClass(LotBinding.class).addAnnotatedClass(LotMaster.class)
                .buildMetadata().buildSessionFactory()) {
            assertThat(factory.isOpen()).isTrue();
            ManualLotReceiptCustomRepo repo = new ManualLotReceiptCustomRepo(jdbc) {
                @Override
                public int getBatchSize() {
                    return 2;
                }
            };
            LotBindingCustomRepo bindingRepo = new LotBindingCustomRepo();
            LotMasterCustomRepo masterRepo = new LotMasterCustomRepo();
            ReflectionTestUtils.setField(repo, "dbSchema", schema);
            ReflectionTestUtils.setField(bindingRepo, "dbSchema", schema);
            ReflectionTestUtils.setField(masterRepo, "dbSchema", schema);
            ManualLotReceiptResolver resolver = new ManualLotReceiptResolver(repo, mock(RedisLockService.class));
            try (Connection connection = source.getConnection()) {
                connection.setAutoCommit(false);
                List<InvTransactionDTO> lines = List.of(line(1L, true), line(2L, true), line(3L, false));
                ReceiptBatch committed = prepare(resolver, lines);
                save(connection, repo, bindingRepo, masterRepo, committed);
                connection.commit();

                // Hai dòng trùng ngày và một dòng không HSD phải giữ ba danh tính lô.
                Set<Long> catalogIds = lines.stream().map(InvTransactionDTO::getSelectedLotCatalogId)
                        .collect(Collectors.toSet());
                Set<Long> lotIds = committed.masters().stream().map(LotMasterDTO::getId).collect(Collectors.toSet());
                assertThat(catalogIds).hasSize(3);
                assertThat(repo.findReceiptCatalogs(context, catalogIds)).hasSize(3).allSatisfy(receipt -> {
                    assertThat(receipt.binding().getFirstHeaderId()).isEqualTo(1000L);
                    assertThat(receipt.binding().getFirstTransactionId()).isIn(1L, 2L, 3L);
                    assertThat(receipt.lotId()).isIn(lotIds);
                });
                assertThat(repo.findReceiptMasters(context, lotIds)).hasSize(3).allSatisfy(master -> {
                    InvTransactionDTO line = lines.stream()
                            .filter(value -> value.getId().equals(master.getInvTransactionId())).findFirst().orElseThrow();
                    assertThat(master.getLotCatalogId()).isEqualTo(line.getSelectedLotCatalogId());
                    assertThat(master.getManufacturedAt()).isEqualTo(line.getManufacturedAt());
                    assertThat(master.getExpiredDate()).isEqualTo(line.getExpiredAt());
                    assertThat(master.getAvailable()).isEqualByComparingTo("1");
                    assertThat(master.getVersion()).isZero();
                });
                assertThat(repo.findReceiptCatalogs(RequestContext.of(138L, "other"), catalogIds)).isEmpty();
                assertThat(repo.findReceiptMasters(RequestContext.of(138L, "other"), lotIds)).isEmpty();

                // Chunk đầu đã ghi: trùng mã ở chunk sau phải rollback toàn bộ catalog vừa thêm.
                ReceiptBatch incoming = prepare(resolver, List.of(line(4L, false), line(5L, false), line(6L, false)));
                List<LotCatalog> inserts = new ArrayList<>(incoming.catalogInserts());
                LotCatalog duplicate = catalog(999L, null);
                duplicate.setCode(committed.catalogInserts().getFirst().getCode());
                duplicate.setNormalizedCode(duplicate.getCode());
                inserts.add(duplicate);
                assertThatThrownBy(() -> repo.processInsertCatalogs(connection, context, inserts))
                        .isInstanceOf(BusinessException.class);
                connection.rollback();
                assertCounts(jdbc, schema, 3L);

                // Lỗi ở bước sau master phải rollback catalog, binding và master cùng connection.
                save(connection, repo, bindingRepo, masterRepo, incoming);
                connection.rollback();
                assertCounts(jdbc, schema, 3L);

                LotBinding binding = committed.bindings().getFirst().binding();
                bindingRepo.processSaveAll(connection, context,
                        List.of(new ManualLotReceiptResolver.PendingBinding(binding, false)));
                connection.commit();
                repo.processInsertCatalogs(connection, context, List.of(catalog(999L, null)));
                // Writer khác đã tăng version; bản cũ phải thất bại và không để sót catalog mới.
                assertThatThrownBy(() -> bindingRepo.processSaveAll(connection, context,
                        List.of(new ManualLotReceiptResolver.PendingBinding(binding, false))))
                        .isInstanceOf(BusinessException.class);
                connection.rollback();
                assertCounts(jdbc, schema, 3L);
                assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".lot_binding WHERE id=:id",
                        Map.of("id", binding.getId()), Long.class)).isEqualTo(1L);
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
            jdbc.getJdbcTemplate().execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    private LotCatalog catalog(Long id, Instant expiry) {
        return LotCatalog.builder().id(id).companyId(137L).code("LOT-" + id).normalizedCode("LOT-" + id)
                .name("Lot " + id).validFrom(now.minusSeconds(86400)).validTo(now.plusSeconds(8640000))
                .expiredAt(expiry).status(1).version(0L).createDate(now).modifiedDate(now).build();
    }

    private ReceiptBatch prepare(ManualLotReceiptResolver resolver, List<InvTransactionDTO> lines) {
        InvHeaderDTO header = InvHeaderDTO.builder().id(1000L).code("GR-AUTO").transaction("GR")
                .transType("GR-PO").application("scm-po-service").transDate(now).syncAuto(true).build();
        ReceiptBatch batch = resolver.prepare(context, header, lines, line -> "AUTO-" + codeSequence.incrementAndGet());
        for (InvTransactionDTO line : lines) {
            LotMasterDTO movement = LotMasterDTO.builder().companyId(137L).itemId(10L).siteId(30L).warehouseId(40L)
                    .unit("EA").quantity(BigDecimal.ONE).available(BigDecimal.ONE).unitCost(BigDecimal.ONE)
                    .totalAmount(BigDecimal.ONE).build();
            resolver.resolve(context, header, line, movement, batch);
        }
        return batch;
    }

    private void save(Connection connection, ManualLotReceiptCustomRepo repo, LotBindingCustomRepo bindingRepo,
                      LotMasterCustomRepo masterRepo, ReceiptBatch batch) {
        repo.processInsertCatalogs(connection, context, batch.catalogInserts());
        bindingRepo.processSaveAll(connection, context, batch.bindings());
        masterRepo.processSaveAll(connection, context, batch.masters());
    }

    private void assertCounts(NamedParameterJdbcTemplate jdbc, String schema, long expected) {
        for (String table : List.of("lot_catalog", "lot_binding", "lot_master")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + schema + "." + table, Map.of(), Long.class))
                    .as(table).isEqualTo(expected);
        }
    }

    private InvTransactionDTO line(Long id, boolean managed) {
        InvTransactionDTO line = InvTransactionDTO.builder().id(id).itemId(10L).itemCode("A")
                .siteId(30L).warehouseId(40L).useManualLot(true).build();
        ItemDTO item = ItemDTO.builder().id(10L).code("A").expiryManaged(managed).build();
        if (managed) {
            item.setExpiryCalculationMethod("MANUFACTURE_DATE");
            item.setExpiryDays(30);
            line.setManufacturedAt(now.minusSeconds(86400));
        }
        ReceiptExpiryPolicy.capture(line, null, item, now);
        ReceiptExpiryPolicy.freeze(line);
        return line;
    }

    private static DriverManagerDataSource isolatedSource() throws Exception {
        String url = required("EXPIRY_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_expiry_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, required("EXPIRY_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
                ResultSet result = sql.executeQuery("SELECT current_setting('data_directory')")) {
            assertThat(result.next()).isTrue();
            assertThat(Path.of(result.getString(1)).toRealPath())
                    .isEqualTo(Path.of(required("EXPIRY_TEST_DATA_DIRECTORY")).toRealPath());
        }
        return source;
    }

    private static String required(String name) {
        String value = System.getenv(name);
        assertThat(value).as(name).isNotBlank();
        return value;
    }
}

package com.xdp.inv.service.stock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.Config;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Kiểm chứng beta opt-in bằng repository/SQL thật. PostgreSQL bắt buộc READ ONLY,
 * DDL/Flyway tắt, cuối mỗi ca rollback; không gửi workflow, gọi API ngoài hoặc ghi dữ liệu beta.
 * Credential chỉ đọc từ profile hiện hữu trong bộ nhớ, tuyệt đối không sao chép hoặc in ra báo cáo.
 */
@DataJpaTest(showSql = false, properties = {
        "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false", "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service",
        "logging.level.org.hibernate.SQL=OFF", "logging.level.org.springframework.jdbc=OFF",
        "logging.level.org.hibernate.orm.jdbc.bind=OFF", "nspace.jobs.defaults.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("beta")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "INV_DOCUMENT_BETA_READ_ONLY_TEST", matches = "true")
class InventoryDocumentBetaReadOnlyTest {

    private static final Logger LOG = LoggerFactory.getLogger(InventoryDocumentBetaReadOnlyTest.class);
    private static final Properties BETA = betaProperties();
    private static final String DATABASE = Optional.ofNullable(System.getenv("INV_DOCUMENT_BETA_DATABASE"))
            .orElse(BETA.getProperty("DB_NAME"));
    private static final Set<String> BETA_DATABASES = Set.of("nspace", "smartfarm", "sph", "spp", "maruni");

    private final EntityManager entityManager;
    private final NamedParameterJdbcTemplate jdbc;

    private ConfigService configs;
    private InventoryDocumentValidator validator;
    private RequestContext context;

    @Autowired
    InventoryDocumentBetaReadOnlyTest(EntityManager entityManager, NamedParameterJdbcTemplate jdbc) {
        this.entityManager = entityManager;
        this.jdbc = jdbc;
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        assertThat(BETA_DATABASES).contains(DATABASE);
        String url = "jdbc:postgresql://" + BETA.getProperty("DB_HOST") + ":" + BETA.getProperty("DB_PORT")
                + "/" + DATABASE + "?connectTimeout=10&socketTimeout=45&ApplicationName=scm-inv-document-readonly";
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> BETA.getProperty("DB_USERNAME"));
        registry.add("spring.datasource.password", () -> BETA.getProperty("DB_PASSWORD"));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> 2);
        registry.add("spring.datasource.hikari.connection-timeout", () -> 15000);
    }

    @BeforeEach
    void requireReadOnlyDatabaseAndLoadRealRepositories() {
        // Chặn ghi tại PostgreSQL, không chỉ tin annotation hoặc lời hứa của test.
        jdbc.getJdbcTemplate().execute("SET TRANSACTION READ ONLY");
        jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout='30s'");
        jdbc.getJdbcTemplate().execute("SET LOCAL lock_timeout='2s'");
        assertThat(jdbc.queryForObject("SELECT current_database()", Map.of(), String.class)).isEqualTo(DATABASE);
        assertThat(jdbc.queryForObject("SHOW transaction_read_only", Map.of(), String.class)).isEqualTo("on");
        Long companyId = jdbc.queryForObject("""
                SELECT company_id FROM scm_inv_service.inv_header
                GROUP BY company_id ORDER BY COUNT(*) DESC,company_id LIMIT 1
                """, Map.of(), Long.class);
        assertThat(companyId).isNotNull();
        context = RequestContext.of(companyId, "inventory-document-beta-readonly");
        configs = new ConfigService(new JpaRepositoryFactory(entityManager).getRepository(ConfigRepo.class));
        validator = new InventoryDocumentValidator(configs,
                new JpaRepositoryFactory(entityManager).getRepository(InvTransactionRepo.class), new ObjectMapper(),
                StockCatalogTestFixture.catalog(jdbc, "scm_inv_service"));
    }

    @Test
    void realConfigurationAndNativeScopeQueryAgreeWithAllStoredStates() {
        ConfigRepo repo = new JpaRepositoryFactory(entityManager).getRepository(ConfigRepo.class);
        Optional<Config> config = repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                context.getCompanyId(), "item_site", 1);
        Map<String, Object> scope = jdbc.queryForMap("""
                SELECT COUNT(*) total_rows,COUNT(*) FILTER(WHERE site_id=0) company_rows,
                       COUNT(*) FILTER(WHERE site_id>0) site_rows,
                       COUNT(*) FILTER(WHERE site_id IS NULL OR site_id<0) invalid_rows
                FROM scm_inv_service.item_site WHERE company_id=:companyId
                """, Map.of("companyId", context.getCompanyId()));
        if (config.isEmpty() || config.get().getConfig() == null
                || !Set.of("COMPANY", "SITE").contains(String.valueOf(config.get().getConfig().get("type"))
                        .toUpperCase(Locale.ROOT))) {
            assertCode(() -> configs.isCompany(context), ValidationCode.item_site_config_required);
            LOG.info("BETA_DOCUMENT_CONFIG database={} company={} result=MISSING_OR_INVALID scope={}",
                    DATABASE, context.getCompanyId(), scope);
            return;
        }
        boolean company = ConfigService.isCompany(config.get().getConfig());
        boolean incompatible = ((Number) scope.get("invalid_rows")).longValue() > 0
                || ((Number) scope.get(company ? "site_rows" : "company_rows")).longValue() > 0;
        assertThat(repo.hasIncompatibleItemSiteScope(context.getCompanyId(), company)).isEqualTo(incompatible);
        if (incompatible) {
            assertCode(() -> configs.isCompany(context), ValidationCode.item_site_config_changed);
        } else {
            assertThat(configs.isCompany(context)).isEqualTo(company);
        }
        LOG.info("BETA_DOCUMENT_CONFIG database={} company={} level={} blocked={} scope={}",
                DATABASE, context.getCompanyId(), company ? "COMPANY" : "SITE", incompatible, scope);
    }

    @Test
    void existingNonDuplicateDocumentsPassConfigurationAndStorageChecksInOneBatch() {
        requireCompatibleConfiguration();
        List<InventoryDocumentValidator.Document> documents = uniqueDocuments();
        assumeTrue(!documents.isEmpty(), "Beta không có phiếu mẫu không trùng để đối chiếu");
        Instant start = Instant.now();
        assertThatCode(() -> validateBatch(documents)).doesNotThrowAnyException();
        LOG.info("BETA_DOCUMENT_VALID database={} company={} headers={} elapsedMs={}",
                DATABASE, context.getCompanyId(), documents.size(), Duration.between(start, Instant.now()).toMillis());
    }

    @Test
    void existingDuplicateRowsAreRejectedUsingActualBetaStorageKeys() {
        requireCompatibleConfiguration();
        List<InventoryDocumentValidator.Document> documents = jdbc.query("""
                SELECT h.id,h.code,h.transaction FROM scm_inv_service.inv_header h
                WHERE h.company_id=:companyId AND EXISTS (
                  SELECT 1 FROM scm_inv_service.inv_transaction t
                  WHERE t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                  GROUP BY t.item_id,t.site_id,t.warehouse_id,NULLIF(t.location_id,0) HAVING COUNT(*)>1)
                ORDER BY h.id DESC LIMIT 1
                """, Map.of("companyId", context.getCompanyId()), (row, index) ->
                new InventoryDocumentValidator.Document(row.getLong("id"), row.getString("code"),
                        row.getString("transaction"), false));
        assumeTrue(!documents.isEmpty(), "Beta không có phiếu trùng; trường hợp âm đã có fixture PostgreSQL riêng");
        assertCode(() -> validator.validate(context, documents.getFirst()),
                ValidationCode.inv_header_duplicate_item_storage);
        LOG.info("BETA_DOCUMENT_DUPLICATE database={} company={} rejected=true", DATABASE, context.getCompanyId());
    }

    @Test
    void migrationPreflightAuditsAllCompaniesWithoutApplyingDdl() {
        Map<String, Object> health = jdbc.queryForMap("""
                WITH levels AS (
                  SELECT company_id,BOOL_OR(site_id=0) company_level,BOOL_OR(site_id>0) site_level,
                         BOOL_OR(company_id IS NULL OR item_id IS NULL OR site_id IS NULL OR site_id<0) invalid
                  FROM scm_inv_service.item_site GROUP BY company_id
                )
                SELECT COUNT(*) companies,COUNT(*) FILTER(WHERE company_level AND site_level) mixed_companies,
                       COUNT(*) FILTER(WHERE invalid) invalid_companies FROM levels
                """, Map.of());
        assertThat(((Number) health.get("companies")).longValue()).isPositive();
        LOG.info("BETA_DOCUMENT_MIGRATION_PREFLIGHT database={} health={}", DATABASE, health);
        List<Map<String, Object>> blockers = jdbc.queryForList("""
                SELECT company_id,COUNT(*) total_rows,COUNT(*) FILTER(WHERE site_id=0) company_rows,
                       COUNT(*) FILTER(WHERE site_id>0) site_rows
                FROM scm_inv_service.item_site GROUP BY company_id
                HAVING (BOOL_OR(site_id=0) AND BOOL_OR(site_id>0))
                    OR BOOL_OR(company_id IS NULL OR item_id IS NULL OR site_id IS NULL OR site_id<0)
                ORDER BY company_id
                """, Map.of());
        LOG.info("BETA_DOCUMENT_MIGRATION_BLOCKERS database={} blockers={}", DATABASE, blockers);
        assertThat(jdbc.queryForObject("SHOW transaction_read_only", Map.of(), String.class)).isEqualTo("on");
    }

    @Test
    void anActualMixedCompanyIsBlockedBeforeAnyDocumentCouldBeWritten() {
        List<Long> companies = jdbc.queryForList("""
                SELECT company_id FROM scm_inv_service.item_site GROUP BY company_id
                HAVING BOOL_OR(site_id=0) AND BOOL_OR(site_id>0) ORDER BY company_id LIMIT 1
                """, Map.of(), Long.class);
        assumeTrue(!companies.isEmpty(), "Beta không có công ty trộn cấp; fixture riêng đã kiểm trường hợp âm");
        RequestContext mixed = RequestContext.of(companies.getFirst(), "inventory-document-beta-readonly");
        assertThatThrownBy(() -> configs.isCompany(mixed)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isIn(ValidationCode.item_site_config_changed.getCode(),
                        ValidationCode.item_site_config_required.getCode()));
        LOG.info("BETA_DOCUMENT_MIXED_SCOPE database={} company={} blocked=true", DATABASE, mixed.getCompanyId());
    }

    @Test
    void existingDraftWithInsufficientItemSiteIsRejectedEvenWithoutChangingBetaRows() {
        requireCompatibleConfiguration();
        List<InventoryDocumentValidator.Document> documents = stockCandidate(true);
        assumeTrue(!documents.isEmpty(),
                "Beta không có phiếu nháp thiếu tồn cấp giá; fixture riêng đã kiểm trường hợp âm");
        assertCode(() -> validator.validate(context, documents.getFirst()),
                ValidationCode.item_site_stock_insufficient);
        LOG.info("BETA_DOCUMENT_STOCK database={} company={} scenario=INSUFFICIENT rejected=true",
                DATABASE, context.getCompanyId());
    }

    @Test
    void existingDraftWithEnoughItemSitePassesTheCurrentStockGuard() {
        requireCompatibleConfiguration();
        List<InventoryDocumentValidator.Document> documents = stockCandidate(false);
        assumeTrue(!documents.isEmpty(), "Beta không có phiếu nháp đủ tồn cấp giá phù hợp để đối chiếu");
        assertThatCode(() -> validator.validate(context, documents.getFirst())).doesNotThrowAnyException();
        LOG.info("BETA_DOCUMENT_STOCK database={} company={} scenario=SUFFICIENT accepted=true",
                DATABASE, context.getCompanyId());
    }

    @Test
    void auditDuplicateProjectionAndTenantScopeRunOnTheRealBetaSchema() {
        List<Long> auditIds = jdbc.queryForList("""
                SELECT id FROM scm_inv_service.inv_audit WHERE company_id=:companyId ORDER BY id DESC LIMIT 20
                """, Map.of("companyId", context.getCompanyId()), Long.class);
        InvAuditDetailRepo repo = new JpaRepositoryFactory(entityManager).getRepository(InvAuditDetailRepo.class);
        Optional<InvAuditDetailRepo.DuplicateItemStorage> duplicate = repo.findDuplicateItemStorage(
                context.getCompanyId(), auditIds.isEmpty() ? List.of(-1L) : auditIds);
        duplicate.ifPresent(row -> {
            assertThat(row.getAuditCode()).isNotBlank();
            assertThat(row.getLotCode()).isNotBlank();
        });
        LOG.info("BETA_DOCUMENT_AUDIT database={} company={} audits={} duplicateFound={}",
                DATABASE, context.getCompanyId(), auditIds.size(), duplicate.isPresent());
    }

    private List<InventoryDocumentValidator.Document> stockCandidate(boolean insufficient) {
        boolean company = configs.isCompany(context);
        // Chọn dòng có snapshot/đơn vị gốc rõ ràng và một dòng hàng để tách kiểm tồn khỏi lỗi trùng.
        // Không thay ngày, lượng hoặc header: Document chỉ là phép kiểm lại READ ONLY của phiếu nháp thực tế.
        return jdbc.query("""
                SELECT h.id,h.code,h.transaction
                FROM scm_inv_service.inv_header h
                JOIN scm_inv_service.inv_transaction t ON t.company_id=h.company_id AND t.inv_header_id=h.id
                JOIN scm_inv_service.item i ON i.company_id=t.company_id AND i.id=t.item_id
                LEFT JOIN scm_inv_service.item_site s ON s.company_id=t.company_id AND s.item_id=t.item_id
                  AND s.site_id=CASE WHEN :company THEN 0 ELSE t.site_id END
                WHERE h.company_id=:companyId AND h.status IN (2,5) AND t.status<>0 AND COALESCE(i.stock,true)
                  AND h.transaction IN ('GI','ADJ-OUT','TRANSFER')
                  AND COALESCE(h.ref_type,'') NOT IN ('DOCUMENT-CANCEL','DOCUMENT-REPOST')
                  AND (SELECT COUNT(*) FROM scm_inv_service.inv_transaction other
                       WHERE other.company_id=h.company_id AND other.inv_header_id=h.id AND other.status<>0)=1
                  AND ((LOWER(t.base_unit)=LOWER(i.unit) AND t.base_quantity>0)
                       OR (t.base_quantity IS NULL AND LOWER(t.unit)=LOWER(i.unit) AND t.quantity>0))
                  AND (s.id IS NULL OR (s.available IS NOT NULL AND LOWER(s.unit)=LOWER(i.unit)))
                  AND (:insufficient = (CASE WHEN LOWER(t.base_unit)=LOWER(i.unit) AND t.base_quantity>0
                          THEN t.base_quantity ELSE t.quantity END > COALESCE(s.available,0)))
                ORDER BY h.id DESC LIMIT 1
                """, Map.of("companyId", context.getCompanyId(), "company", company, "insufficient", insufficient),
                (row, index) -> new InventoryDocumentValidator.Document(row.getLong("id"), row.getString("code"),
                        row.getString("transaction"), true));
    }

    private List<InventoryDocumentValidator.Document> uniqueDocuments() {
        // Mẫu gồm cả phiếu đã ghi sổ: ở đây chỉ đối chiếu cấu hình/trùng dòng, không trừ tồn lần hai.
        // Hai ca stockCandidate kiểm riêng nhu cầu vật lý của phiếu nháp NEW/PENDING.
        return jdbc.query("""
                WITH ranked AS (
                  SELECT h.id,h.code,h.transaction,
                         ROW_NUMBER() OVER(PARTITION BY h.transaction ORDER BY h.trans_date DESC,h.id DESC) position
                  FROM scm_inv_service.inv_header h
                  WHERE h.company_id=:companyId AND h.transaction IN ('GR','GI','ADJ-IN','ADJ-OUT','TRANSFER')
                    AND EXISTS (SELECT 1 FROM scm_inv_service.inv_transaction t
                      WHERE t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0)
                    AND NOT EXISTS (SELECT 1 FROM scm_inv_service.inv_transaction t
                      WHERE t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                      GROUP BY t.item_id,t.site_id,t.warehouse_id,NULLIF(t.location_id,0) HAVING COUNT(*)>1)
                ) SELECT id,code,transaction FROM ranked WHERE position<=4 ORDER BY transaction,id
                """, Map.of("companyId", context.getCompanyId()), (row, index) ->
                new InventoryDocumentValidator.Document(row.getLong("id"), row.getString("code"),
                        row.getString("transaction"), false));
    }

    private void validateBatch(List<InventoryDocumentValidator.Document> documents) {
        // Lấy đúng connection đã gắn transaction JPA; validator không commit/rollback riêng.
        Connection connection = DataSourceUtils.getConnection(jdbc.getJdbcTemplate().getDataSource());
        try {
            assertThat(connection.isReadOnly()).isTrue();
            validator.validate(context, documents);
        } catch (SQLException failure) {
            throw new IllegalStateException("Không kiểm chứng được connection READ ONLY", failure);
        } finally {
            DataSourceUtils.releaseConnection(connection, jdbc.getJdbcTemplate().getDataSource());
        }
    }

    private void requireCompatibleConfiguration() {
        try {
            configs.isCompany(context);
        } catch (BusinessException failure) {
            assumeTrue(false, "Dữ liệu beta đang bị guard cấu hình chặn: " + failure.getCode());
        }
    }

    private static void assertCode(Runnable action, ValidationCode expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(expected.getCode()));
    }

    private static Properties betaProperties() {
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource("application-beta.yml"));
        Properties properties = factory.getObject();
        if (properties == null) {
            throw new IllegalStateException("Không đọc được profile beta");
        }
        return properties;
    }
}

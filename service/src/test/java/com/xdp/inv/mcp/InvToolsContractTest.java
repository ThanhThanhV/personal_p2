package com.xdp.inv.mcp;

import com.xdp.inv.mcp.dto.InvChatDocument.Line;
import com.xdp.inv.mcp.dto.InvChatStock;
import com.xdp.inv.mcp.service.InvCatalogQueryService;
import com.xdp.inv.mcp.service.InvDocumentQueryService;
import com.xdp.inv.mcp.service.InvReportQueryService;
import com.xdp.inv.mcp.service.InvStockQueryService;
import com.xdp.inv.mcp.service.InvTraceQueryService;
import com.xdp.inv.mcp.service.InvReferenceQueryService;
import com.xdp.inv.mcp.tool.InvReferenceTools;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvToolExecutor;
import com.xdp.inv.mcp.tool.InvCatalogTools;
import com.xdp.inv.mcp.tool.InvDocumentTools;
import com.xdp.inv.mcp.tool.InvReportTools;
import com.xdp.inv.mcp.tool.InvStockTools;
import com.xdp.inv.mcp.tool.InvTraceTools;
import com.xdp.mcpcenter.starter.metadata.McpUserContextMeta;
import com.xdp.mcpcenter.starter.skills.McpSkill;
import com.xdp.mcpcenter.starter.skills.McpSkillLoader;
import com.xdp.mcpcenter.starter.skills.McpSkillToolValidator;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.spring.SyncMcpAnnotationProviders;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class InvToolsContractTest {
    @Test
    void actualSpringAiFactoryBuildsTwelveReadOnlyToolsWith3wAndRequiredUserMetadata() {
        List<SyncToolSpecification> specs = SyncMcpAnnotationProviders.toolSpecifications(tools());
        assertThat(specs).hasSize(12);
        for (SyncToolSpecification specification : specs) {
            assertThat(specification.tool().description()).contains("WHEN:", "WHERE:", "WHO:");
            assertThat(specification.tool().annotations().readOnlyHint()).isTrue();
            assertThat(specification.tool().annotations().destructiveHint()).isFalse();
            assertThat(specification.tool().meta()).containsEntry(McpUserContextMeta.META_KEY,
                    McpUserContextMeta.REQUIRED);
            assertThat(specification.tool().inputSchema().toString()).doesNotContain("companyId", "uid");
        }
    }

    @Test
    void packagedRuntimeGuideReferencesOnlyPublishedToolNames() {
        Set<String> names = SyncMcpAnnotationProviders.toolSpecifications(tools()).stream()
                .map(specification -> specification.tool().name()).collect(Collectors.toSet());
        List<McpSkill> skills = McpSkillLoader.load(new PathMatchingResourcePatternResolver(),
                "classpath*:mcp/skills/*.md");
        assertThat(skills).hasSize(1);
        assertThat(skills.getFirst().uri()).isEqualTo("skill://inventory-query");
        assertThat(skills.getFirst().tools()).containsExactlyInAnyOrderElementsOf(names);
        McpSkillToolValidator.validate(skills, names);
    }

    @Test
    void noToolsAreCreatedWhenMcpIsDisabledEvenWithoutBusinessDependencies() {
        new ApplicationContextRunner().withPropertyValues("spring.ai.mcp.server.enabled=false")
                .withUserConfiguration(InvCatalogTools.class, InvStockTools.class,
                        InvDocumentTools.class, InvReportTools.class, InvTraceTools.class, InvReferenceTools.class,
                        InvToolExecutor.class, InvQueryScope.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(InvStockTools.class);
                    assertThat(context).doesNotHaveBean(InvCatalogTools.class);
                    assertThat(context).doesNotHaveBean(InvToolExecutor.class);
                    assertThat(context).doesNotHaveBean(InvQueryScope.class);
                });
    }

    @Test
    void jacksonThreeSerializesQuantityWithoutCostOrAccountingProperties() {
        Line line = new Line();
        line.setQuantity(new BigDecimal("1.123456789012"));
        String json = new ObjectMapper().writeValueAsString(line);
        assertThat(json).contains("1.123456789012").doesNotContain("unitCost", "totalAmount", "debit", "credit");
        assertThat(InvChatStock.Row.class.getRecordComponents()).extracting(component -> component.getName())
                .doesNotContain("unitCost", "totalAmount", "debit", "credit");
    }

    private List<Object> tools() {
        InvToolExecutor executor = mock(InvToolExecutor.class);
        return List.of(new InvCatalogTools(executor, mock(InvQueryScope.class),
                        mock(InvCatalogQueryService.class)),
                new InvStockTools(executor, mock(InvStockQueryService.class)),
                new InvDocumentTools(executor, mock(InvDocumentQueryService.class)),
                new InvReportTools(executor, mock(InvReportQueryService.class)),
                new InvTraceTools(executor, mock(InvTraceQueryService.class)),
                new InvReferenceTools(executor, mock(InvReferenceQueryService.class)));
    }
}

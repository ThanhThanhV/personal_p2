package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemStockUnitsResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ItemStatusResponseTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void statusSurvivesEntitySuggestionAndBaseListMappingAndJson(int status) throws Exception {
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM-10").unit("EA").status(status).build();
        ItemSuggestResponse suggestion = mock(ItemSuggestResponse.class);
        when(suggestion.getId()).thenReturn(10L);
        when(suggestion.getCode()).thenReturn("ITEM-10");
        when(suggestion.getUnit()).thenReturn("EA");
        when(suggestion.getStatus()).thenReturn(status);

        for (ItemDTO dto : List.of(item.toItemDto(), item.fromExchangeDTO(List.of()),
                ItemStockUnitsResponse.from(suggestion), new ItemDTO(10L, "ITEM-10", "Item", "GROUP", status))) {
            assertJsonStatus(dto, status);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void allDetailAndSearchProjectionConstructorsPreserveStatus(int status) throws Exception {
        int projections = 0;
        for (Constructor<?> constructor : ItemDTO.class.getConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length < 30 || types[types.length - 1] != Integer.class) {
                continue;
            }
            Object[] values = new Object[types.length];
            values[0] = 10L;
            values[1] = "ITEM-10";
            values[5] = "EA";
            values[11] = "service";
            values[values.length - 1] = status;
            ItemDTO dto = (ItemDTO) constructor.newInstance(values);
            assertJsonStatus(dto, status);
            assertThat(dto.getItemType()).isEqualTo("service");
            assertThat(mapper.readTree(mapper.writeValueAsString(dto)).get("itemType").asText()).isEqualTo("service");
            projections++;
        }
        assertThat(projections).isEqualTo(6);
    }

    @Test
    void realHibernateMappingsAcceptDetailSearchAndBaseListProjectionsWithoutDatabase() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry)
                    .addAnnotatedClass(Item.class).addAnnotatedClass(Category.class);
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                Set<String> methods = Set.of("getItemDTOByIds", "getItemDTOByCodes",
                        "findItemDTOByIds", "findItemDTOByCodes", "findSearch", "getListBaseItem");
                for (Method method : ItemRepo.class.getMethods()) {
                    if (methods.contains(method.getName())) {
                        session.createQuery(method.getAnnotation(Query.class).value(), ItemDTO.class);
                    }
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private void assertJsonStatus(ItemDTO dto, int expected) throws Exception {
        assertThat(dto.getStatus()).isEqualTo(expected);
        String json = mapper.writeValueAsString(dto);
        assertThat(mapper.readTree(json).get("status").isIntegralNumber()).isTrue();
        assertThat(mapper.readTree(json).get("status").intValue()).isEqualTo(expected);
        assertThat(mapper.readValue(json, ItemDTO.class).getStatus()).isEqualTo(expected);
    }
}

package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.support.AuditStorageValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Ma tran pham vi kiem ke dung quy tac vi tri la/cap kho cua nhap xuat. */
class AuditStorageValidatorTest {
    final RequestContext context = RequestContext.of(137L, "test");
    final SiteService sites = mock(SiteService.class);
    final WarehouseRepo warehouses = mock(WarehouseRepo.class);
    final WarehouseLocationRepo locations = mock(WarehouseLocationRepo.class);
    final AuditStorageValidator validator = new AuditStorageValidator(
            sites, warehouses, locations, mock(ConfigService.class));
    final Site site = Site.builder().id(2L).companyId(137L).code("SITE").isLocation(true).build();
    final Warehouse warehouse = Warehouse.builder().id(3L).companyId(137L).code("WH").siteId(2L).maxLocationType("row").build();
    final WarehouseLocation location = WarehouseLocation.builder().id(4L).companyId(137L).code("LOC")
            .warehouseId(3L).level(1).isLeaf(true).type("zone").build();

    void fixture() {
        when(sites.findByCode(context, "SITE")).thenReturn(site);
        when(sites.findById(context, 2L)).thenReturn(site);
        when(warehouses.findByCompanyIdAndCode(137L, "WH")).thenReturn(Optional.of(warehouse));
        when(warehouses.findByCompanyIdAndId(137L, 3L)).thenReturn(Optional.of(warehouse));
        when(locations.findByCompanyIdAndCode(137L, "LOC")).thenReturn(Optional.of(location));
        when(locations.findByCompanyIdAndId(137L, 4L)).thenReturn(Optional.of(location));
    }

    @Test
    void webCodeVaMobileIdCungPhamViChuan() {
        fixture();
        assertThat(validator.resolve(context, "SITE", null, "WH", null, "LOC", null))
                .isEqualTo(new AuditStorageValidator.Storage(2L, 3L, 4L));
        assertThat(validator.resolve(context, null, 2L, null, 3L, null, 4L))
                .isEqualTo(new AuditStorageValidator.Storage(2L, 3L, 4L));
    }

    @Test
    void luuChapNhanDuBonToHopMaVaIdCuaKhoViTri() {
        fixture();
        var expected = new AuditStorageValidator.Storage(2L, 3L, 4L);
        assertThat(validator.resolve(context, "SITE", null, "WH", null, "LOC", null)).isEqualTo(expected);
        assertThat(validator.resolve(context, "SITE", null, "WH", null, null, 4L)).isEqualTo(expected);
        assertThat(validator.resolve(context, "SITE", null, null, 3L, "LOC", null)).isEqualTo(expected);
        assertThat(validator.resolve(context, "SITE", null, null, 3L, null, 4L)).isEqualTo(expected);
        assertThat(validator.resolve(context, "SITE", 2L, "WH", 3L, "LOC", 4L)).isEqualTo(expected);
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 2L, "WH", 99L, "LOC", 4L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 2L, "WH", 3L, "LOC", 99L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void uuTienIdVaDoiChieuCodeKhiGuiCaHai() {
        fixture();
        assertThat(validator.resolve(context, "SITE", 2L, "WH", 3L, "LOC", 4L))
                .isEqualTo(new AuditStorageValidator.Storage(2L, 3L, 4L));
        verify(sites).findById(context, 2L);
        verify(warehouses).findByCompanyIdAndId(137L, 3L);
        verify(locations).findByCompanyIdAndId(137L, 4L);
        verify(sites, never()).findByCode(any(), anyString());
        verify(warehouses, never()).findByCompanyIdAndCode(anyLong(), anyString());
        verify(locations, never()).findByCompanyIdAndCode(anyLong(), anyString());
        assertThatThrownBy(() -> validator.resolve(context, "SAI", 2L, "WH", 3L, "LOC", 4L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 2L, "SAI", 3L, "LOC", 4L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 2L, "WH", 3L, "SAI", 4L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void idKhongHopLeKhongDuocRoiVeCode() {
        fixture();
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 0L, "WH", 3L, "LOC", 4L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 2L, "WH", 0L, "LOC", 4L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> validator.resolve(context, "SITE", 2L, "WH", 3L, "LOC", 0L))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(sites, warehouses, locations);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "warehouse", "site", "branch", "level", "type", "code-id", "tenant", "same-code"})
    void chanPhamViSaiTruocLuu(String error) {
        fixture();
        String locationCode = "LOC"; Long locationId = null;
        switch (error) {
            case "missing" -> locationCode = null;
            case "warehouse" -> location.setWarehouseId(99L);
            case "site" -> warehouse.setSiteId(99L);
            case "branch" -> location.setIsLeaf(false);
            case "level" -> location.setLevel(0);
            case "type" -> { warehouse.setMaxLocationType("zone"); location.setType("rack"); }
            case "code-id" -> locationId = 99L;
            case "tenant" -> when(locations.findByCompanyIdAndCode(137L, "LOC")).thenReturn(Optional.empty());
            case "same-code" -> location.setCode("WH");
        }
        String code = locationCode; Long id = locationId;
        assertThatThrownBy(() -> validator.resolve(context, "SITE", null, "WH", null, code, id))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void nhaMayKhongViTriChiKiemKeCapKho() {
        fixture(); site.setIsLocation(false);
        assertThat(validator.resolve(context, "SITE", null, "WH", null, null, null).locationId()).isNull();
        assertThatThrownBy(() -> validator.resolve(context, "SITE", null, "WH", null, "LOC", null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> validator.resolve(context, null, 2L, null, 3L, null, 4L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void maTranCapViTriKhoKhongChoVuotCapCauHinh() {
        fixture();
        // MaxLocationType la cap sau nhat duoc phep; cac cap cha van hop le neu la vi tri la.
        for (String type : new String[]{"zone", "rack", "row"}) {
            warehouse.setMaxLocationType("row"); location.setType(type);
            assertThat(validator.resolve(context, "SITE", null, "WH", null, "LOC", null).locationId()).isEqualTo(4L);
        }
        warehouse.setMaxLocationType("rack"); location.setType("row");
        assertThatThrownBy(() -> validator.resolve(context, "SITE", null, "WH", null, "LOC", null))
                .isInstanceOf(BusinessException.class);
        warehouse.setMaxLocationType("zone"); location.setType("rack");
        assertThatThrownBy(() -> validator.resolve(context, "SITE", null, "WH", null, "LOC", null))
                .isInstanceOf(BusinessException.class);
    }
}

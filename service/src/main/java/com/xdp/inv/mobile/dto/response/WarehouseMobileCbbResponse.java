package com.xdp.inv.mobile.dto.response;

import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseMobileCbbResponse extends XDPBaseDTO implements CacheId<Long> {

    @Schema(description = "Tên đối tượng")
    String name;

    @Override
    @CacheIndex(name = "code", priority = 10)
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    public String getCode() {
        return super.getCode();
    }
}

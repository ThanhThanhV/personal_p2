package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class BasicSearch {

    // Tìm kiếm theo mã giao dịch, mã hóa đơn , số chứng từ
    @Builder.Default
    private String keyword = "#";

    @Builder.Default
    private Integer status = -1;

    @Builder.Default
    private Long id = -1L;

    @Builder.Default
    private Set<Long> ids=Set.of(-1L);

    public Set<Long> getIds() {
        if (ids == null) {
            return Set.of(-1L);
        }
        return ids;
    }


    public String getKeyword() {
        if (keyword != null && !keyword.isEmpty()) {
            return keyword.toLowerCase();
        } else {
            return "#";
        }
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

    public void setKeyword(String keyword) {
        this.keyword = ObjectUtils.isEmpty(keyword) ? "#" : keyword;
    }

    public void setId(Long id) {
        this.id = ObjectUtils.isEmpty(id) ? -1L : id;
    }

}

package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvAccountingRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_accounting_idx", columnList = "companyId, itemTransactionId"),
        @Index(name = "inv_accounting_type_idx", columnList = "companyId, type"),
        @Index(name = "inv_accounting_accounting_idx", columnList = "companyId, accounting"),
        @Index(name = "inv_accounting_segment_idx", columnList = "companyId, segmentId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAccounting extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long companyId;
    private Long itemTransactionId;
    private String accounting;
    private String segmentId;
    //debit, credit
    private String type;
    //bản tệ
    private Double amount;

    @JsonIgnore
    private String hash;

    public static List<InvAccounting> of(RequestContext context, List<InvAccountingRequest> requests) {
        return requests.stream().map(item -> InvAccounting.of(context, item)).toList();
    }

    public static InvAccounting of(RequestContext context, InvAccountingRequest request) {
        return InvAccounting.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .itemTransactionId(request.getItemTransactionId())
                .accounting(request.getAccounting())
                .hash(createHash(context, request))
                .segmentId(request.getSegmentId())
                .type(request.getType())
                .amount(request.getAmount())
                .build();
    }

    public void updateFrom(RequestContext context, InvAccountingRequest request) {
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
        if (request.getItemTransactionId() != null) {
            this.itemTransactionId = request.getItemTransactionId();
        }
        if (request.getAccounting() != null) {
            this.accounting = request.getAccounting();
        }
        if (request.getSegmentId() != null) {
            this.segmentId = request.getSegmentId();
        }
        if (request.getType() != null) {
            this.type = request.getType();
        }
        if (request.getAmount() != null) {
            this.amount = request.getAmount();
        }
    }

    public static String createHash(RequestContext context, InvAccountingRequest request) {
        return context.getCompanyId() + "#" + request.getItemTransactionId() + "#" + request.getType() + "#" + request.getAccounting() + "#" + request.getSegmentId();
    }

}

package com.xdp.inv.dto.pos;

import com.xdp.inv.model.pos.DoDetails;
import com.xdp.inv.model.pos.DoHeader;
import lombok.Data;
import lombok.ToString;

import java.util.List;

@Data
@ToString
public class DoHeaderOldDto {
    Long cid;
    String uid;
    DoHeader doHeader;
    List<DoDetails> details;
    List<Long> arIds;
}
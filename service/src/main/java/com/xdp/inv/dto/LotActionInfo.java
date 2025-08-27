package com.xdp.inv.dto;

import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LotActionInfo {

    private Long entityId;
    private String type;
    private String action;
    private String command;
    private String entity;


    public static LotActionInfo of(ApplicationConstants.TransactionType type, ApplicationConstants.LotAction action, ApplicationConstants.Command command) {
        return LotActionInfo.builder().type(type.name()).action(action.name()).command(command.name()).build();
    }

    public static LotActionInfo of(String type, String action, String command) {
        return LotActionInfo.builder().type(type).action(action).command(command).build();
    }

    public LotActionInfo cloneAction() {
        return of(this.getType(), this.getAction(), this.getCommand());
    }

}

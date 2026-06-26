package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LotActionInfo {

    @Schema(description = "ID entity")
    private Long entityId;
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;
    @Schema(description = "Action")
    private String action;
    @Schema(description = "Command")
    private String command;
    @Schema(description = "Entity")
    private String entity;

    public static LotActionInfo of(ApplicationConstants.TransactionType type, ApplicationConstants.LotAction action, ApplicationConstants.Command command) {
        return LotActionInfo.builder().type(type.name()).action(action.name()).command(command.name()).build();
    }


    public static LotActionInfo createLotTransfer(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.TRANSFER, command);
    }

    public static LotActionInfo createNewLot(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.CREATE, command);
    }

    public static LotActionInfo createSplit(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.SPLIT, command);
    }

    public static LotActionInfo createClose(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.CLOSE, command);
    }

    public static LotActionInfo createAdjustment(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.ADJUSTMENT, command);
    }

    public static LotActionInfo createMerge(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.MERGE, command);
    }

    public static LotActionInfo createPick(ApplicationConstants.Command command) {
        return of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.PICK, command);
    }

    public static LotActionInfo of(String type, String action, String command) {
        return LotActionInfo.builder().type(type).action(action).command(command).build();
    }

    public LotActionInfo cloneAction() {
        return of(this.getType(), this.getAction(), this.getCommand());
    }

    public static LotActionInfo createIssue(ApplicationConstants.Command command, String transType, String reason) {
        return LotActionInfo.builder()
            .type("ISSUE")
            .action("ISSUE")
            .command(command.name())
            .entity(transType)
            .build();
    }

}

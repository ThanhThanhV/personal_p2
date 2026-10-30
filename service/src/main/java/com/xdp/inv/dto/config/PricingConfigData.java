package com.xdp.inv.dto.config;


import lombok.Data;



@Data
public class PricingConfigData {

    Long id;

    String type;

    String config;

    Boolean defaultManageLot;

    Boolean defaultManageSerial;

}

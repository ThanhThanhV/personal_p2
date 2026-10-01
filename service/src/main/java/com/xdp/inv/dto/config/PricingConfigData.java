package com.xdp.inv.dto.config;


import lombok.Data;



@Data
public class PricingConfigData {

    String type;

    String config;

    Boolean defaultManageLot;

    Boolean defaultManageSerial;

}
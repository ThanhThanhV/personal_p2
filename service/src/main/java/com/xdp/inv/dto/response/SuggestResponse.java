package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SuggestResponse implements ItemSuggestResponse, Serializable {

   private Long id;
   private String code;
   private String name;
   private String pricingMethod;
   private String accountId;
   private String unit;
   private List<String> exchanges;

}

package com.emitraApps.dto.service.dsap;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Payload sent to webservice: /dsap/api/v1/applicationStatus and /dsap/api/v1/applicationTracking
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DsapWsSearchRequest {

	@JsonProperty("SearchType")
	private String searchType;

	@JsonProperty("SearchValue1")
	private String searchValue1;

	@JsonProperty("SearchValue2")
	private String searchValue2;

	@JsonProperty("emitraId")
	private Long emitraId;

	@JsonProperty("ipAddress")
	private String ipAddress;

}

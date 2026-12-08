package com.emitraApps.dto.service.dsap;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Payload sent to webservice: /dsap/api/v1/silicosisApplicationStatus
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DsapWsSilicosisRequest {

	@JsonProperty("RegistrationNo")
	private String registrationNo;

	@JsonProperty("emitraId")
	private Long emitraId;

	@JsonProperty("ipAddress")
	private String ipAddress;

}

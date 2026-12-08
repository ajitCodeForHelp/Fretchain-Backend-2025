package com.emitraApps.dto.service.dsap;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Response wrapper returned by the webservice DSAP APIs:
 * { "httpStatus": 200, "success": true, "response": { ...department response... } }
 */
@Getter
@Setter
@ToString
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DsapWsResponseDto {

	private Integer httpStatus;
	private Boolean success;
	private JsonNode response;

}

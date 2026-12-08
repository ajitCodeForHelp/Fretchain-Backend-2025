package com.emitraApps.dto.service.dsap;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** DSAP APIs exposed through the webservice; apiName is stored in the internal log table. */
@Getter
@AllArgsConstructor
public enum DsapApiType {

	APPLICATION_STATUS("applicationStatus"),
	APPLICATION_TRACKING("applicationTracking"),
	SILICOSIS_APPLICATION_STATUS("silicosisApplicationStatus");

	private final String apiName;

}

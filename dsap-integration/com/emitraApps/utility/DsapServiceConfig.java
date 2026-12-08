package com.emitraApps.utility;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "dsap")
public class DsapServiceConfig {

	/** e-Mitra service ids used for back-to-back (token) transactions */
	private String applicationStatusServiceId;
	private String applicationTrackingServiceId;
	private String silicosisApplicationStatusServiceId;

}

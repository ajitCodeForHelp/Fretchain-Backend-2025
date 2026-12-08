package com.emitraApps.feignClient;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import com.emitraApps.dto.service.dsap.DsapWsResponseDto;
import com.emitraApps.dto.service.dsap.DsapWsSearchRequest;
import com.emitraApps.dto.service.dsap.DsapWsSilicosisRequest;
import com.raj.emitra.FeignConfig;

@FeignClient(name = "emitra-webservice", url = "${webservice.microservice.url}", path = "${dsap.microservice.path}", configuration = {
		FeignConfig.class }, contextId = "emitraDSAPClient")
public interface DSAPFeignClient {

	@PostMapping(value = "/applicationStatus", consumes = "application/json", produces = "application/json")
	DsapWsResponseDto applicationStatus(@RequestBody DsapWsSearchRequest request);

	@PostMapping(value = "/applicationTracking", consumes = "application/json", produces = "application/json")
	DsapWsResponseDto applicationTracking(@RequestBody DsapWsSearchRequest request);

	@PostMapping(value = "/silicosisApplicationStatus", consumes = "application/json", produces = "application/json")
	DsapWsResponseDto silicosisApplicationStatus(@RequestBody DsapWsSilicosisRequest request);

}

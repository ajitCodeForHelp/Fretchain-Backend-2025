package com.emitraApps.service;

import com.emitraApps.dto.service.dsap.DsapRequestDto;

public interface DSAPService {

	Object getDsapApplicationStatus(DsapRequestDto dsapRequestDto);

	Object getDsapApplicationTracking(DsapRequestDto dsapRequestDto);

	Object getDsapSilicosisApplicationStatus(DsapRequestDto dsapRequestDto);

}

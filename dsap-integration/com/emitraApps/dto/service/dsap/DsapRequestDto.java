package com.emitraApps.dto.service.dsap;

import javax.validation.constraints.NotBlank;

import com.emitraApps.dto.common.BaseDTO;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Request DTO received by the revamp DSAP APIs (/services/v3/dsap/**).
 * Common session fields (emitraId, ssoId, entityTypeId) come from BaseDTO, same as UDHRequestDto.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DsapRequestDto extends BaseDTO {

	private static final long serialVersionUID = 1L;

	private String macAddress;
	private String ipAddress;

	private String transMobileNum;

	private String isMerchant;
	private String merchantCode;

	private String userSsoId;

	/** APP / JAN / AADHAAR */
	@NotBlank(message = "searchType is mandatory!", groups = { ApplicationStatusValidator.class })
	private String searchType;

	@NotBlank(message = "searchValue1 is mandatory!", groups = { ApplicationStatusValidator.class })
	private String searchValue1;

	/** Mandatory only when searchType = JAN (validated in service) */
	private String searchValue2;

	@NotBlank(message = "registrationNo is mandatory!", groups = { SilicosisStatusValidator.class })
	private String registrationNo;

	public interface ApplicationStatusValidator {
	}

	public interface SilicosisStatusValidator {
	}

}

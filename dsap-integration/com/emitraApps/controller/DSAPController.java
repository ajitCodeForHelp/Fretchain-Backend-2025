package com.emitraApps.controller;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.Errors;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.emitraApps.dto.common.ResponseData;
import com.emitraApps.dto.service.dsap.DsapRequestDto;
import com.emitraApps.exception.CustomException;
import com.emitraApps.service.DSAPService;
import com.emitraApps.utility.CommonUtil;
import com.emitraApps.utility.Constant;
import com.rajasthan.emitra.dto.LoggedUser;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import springfox.documentation.annotations.ApiIgnore;

@CrossOrigin
@RestController
@RequestMapping("/services/v3/dsap")
@Slf4j
@AllArgsConstructor
public class DSAPController extends BaseController {

	private final DSAPService dsapService;

	/** Scooty scheme application status (SearchType: APP / JAN / AADHAAR) */
	@PostMapping("/getDsapApplicationStatus")
	public ResponseEntity<ResponseData> getDsapApplicationStatus(
			@RequestBody @Validated(DsapRequestDto.ApplicationStatusValidator.class) DsapRequestDto dsapRequestDto,
			@ApiIgnore Errors result, HttpServletRequest httpServletRequest) {

		if (result.hasErrors()) {
			return super.requestValidate(result);
		} else {
			authorizeAndValidateDsapRequestDto(dsapRequestDto, httpServletRequest);
			return super.successResponse(dsapService.getDsapApplicationStatus(dsapRequestDto));
		}
	}

	/** Application tracking (SearchType: APP / JAN / AADHAAR) */
	@PostMapping("/getDsapApplicationTracking")
	public ResponseEntity<ResponseData> getDsapApplicationTracking(
			@RequestBody @Validated(DsapRequestDto.ApplicationStatusValidator.class) DsapRequestDto dsapRequestDto,
			@ApiIgnore Errors result, HttpServletRequest httpServletRequest) {

		if (result.hasErrors()) {
			return super.requestValidate(result);
		} else {
			authorizeAndValidateDsapRequestDto(dsapRequestDto, httpServletRequest);
			return super.successResponse(dsapService.getDsapApplicationTracking(dsapRequestDto));
		}
	}

	/** Silicosis application status by Registration No */
	@PostMapping("/getDsapSilicosisApplicationStatus")
	public ResponseEntity<ResponseData> getDsapSilicosisApplicationStatus(
			@RequestBody @Validated(DsapRequestDto.SilicosisStatusValidator.class) DsapRequestDto dsapRequestDto,
			@ApiIgnore Errors result, HttpServletRequest httpServletRequest) {

		if (result.hasErrors()) {
			return super.requestValidate(result);
		} else {
			authorizeAndValidateDsapRequestDto(dsapRequestDto, httpServletRequest);
			return super.successResponse(dsapService.getDsapSilicosisApplicationStatus(dsapRequestDto));
		}
	}

	/** Authorize and Validate DSAP Request Dto (same rules as UDH) */
	private void authorizeAndValidateDsapRequestDto(DsapRequestDto dsapRequestDto,
			HttpServletRequest httpServletRequest) {

		LoggedUser loginParams = initializeSessionData(httpServletRequest);

		LOGGER.info("DSAP Login Params--->" + loginParams);

		if (!loginParams.isMerchant()) {
			if (loginParams.getSsoId() != null) {
				dsapRequestDto.setEmitraId(loginParams.getEmitraId());
				dsapRequestDto.setSsoId(loginParams.getSsoId());
				dsapRequestDto.setIsMerchant("N");
				dsapRequestDto.setEntityTypeId(loginParams.getEntityTypeId());
				dsapRequestDto.setTransMobileNum(loginParams.getMobileNo());
				dsapRequestDto.setUserSsoId(loginParams.getSsoId());
			} else {
				throw new CustomException(Constant.UNAUTHORIZED_MSG, Constant.UNAUTHORIZED_MSG_HIN);
			}
		} else {
			if (dsapRequestDto.getMerchantCode() == null) {
				throw new CustomException(Constant.MERCHANT_CODE_IS_REQUIRED_ENG,
						Constant.MERCHANT_CODE_IS_REQUIRED_HIN);
			}

			if (!dsapRequestDto.getMerchantCode().equals(loginParams.getMerchantCode())) {
				throw new CustomException(Constant.INVALID_MERCHANT_CODE_ENG, Constant.INVALID_MERCHANT_CODE_HIN);
			}

			if (dsapRequestDto.getSsoId() == null) {
				throw new CustomException(Constant.SSOID_REQUIRED_MSG_ENG, Constant.SSOID_REQUIRED_MSG_HIN);
			}

			dsapRequestDto.setIsMerchant("Y");
			dsapRequestDto.setMerchantCode(loginParams.getMerchantCode());

			if (loginParams.getMerchantCode().equalsIgnoreCase(Constant.MERCHANT_CODE_WHATSAPP)
					|| loginParams.getMerchantCode().equalsIgnoreCase(Constant.MERCHANT_CODE_CHATBOT)) {
				dsapRequestDto.setEntityTypeId(8L);
				dsapRequestDto.setTransMobileNum(dsapRequestDto.getSsoId());

				if (dsapRequestDto.getUserSsoId() == null) {
					throw new CustomException(Constant.USER_SSOID_REQUIRED_MSG_ENG,
							Constant.USER_SSOID_REQUIRED_MSG_HIN);
				}
			}

			if (loginParams.getMerchantCode().equalsIgnoreCase(Constant.MERCHANT_CODE_MOBILE_ANDROID)
					|| loginParams.getMerchantCode().equalsIgnoreCase(Constant.MERCHANT_CODE_MOBILE_IOS)
					|| loginParams.getMerchantCode().equalsIgnoreCase(Constant.MERCHANT_CODE_EMITRAPLUS)) {
				if (dsapRequestDto.getEntityTypeId() == null) {
					throw new CustomException(Constant.ENTITY_TYPE_ID_REQUIRED_MSG_ENG,
							Constant.ENTITY_TYPE_ID_REQUIRED_MSG_HIN);
				}
				if (dsapRequestDto.getTransMobileNum() == null) {
					throw new CustomException(Constant.MOBILE_NUM_REQUIRED_ENG, Constant.MOBILE_NUM_REQUIRED_HIN);
				}
				if (dsapRequestDto.getUserSsoId() == null) {
					throw new CustomException(Constant.USER_SSOID_REQUIRED_MSG_ENG,
							Constant.USER_SSOID_REQUIRED_MSG_HIN);
				}
			}
		}

		dsapRequestDto.setIpAddress(CommonUtil.getIpAddr(httpServletRequest));
	}

}

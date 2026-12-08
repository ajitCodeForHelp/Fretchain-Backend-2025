package com.emitraApps.serviceImpl;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import com.emitraApps.dto.BackToBackTxnDTO;
import com.emitraApps.dto.service.dsap.DsapApiType;
import com.emitraApps.dto.service.dsap.DsapRequestDto;
import com.emitraApps.dto.service.dsap.DsapWsResponseDto;
import com.emitraApps.dto.service.dsap.DsapWsSearchRequest;
import com.emitraApps.dto.service.dsap.DsapWsSilicosisRequest;
import com.emitraApps.exception.CustomException;
import com.emitraApps.feignClient.DSAPFeignClient;
import com.emitraApps.service.DSAPService;
import com.emitraApps.utility.BackToBackTransactionUtility;
import com.emitraApps.utility.Constant;
import com.emitraApps.utility.DsapServiceConfig;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.persistence.dao.IDsapDao;
import com.persistence.dao.IUserProfileTbDao;

import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class DSAPServiceImpl implements DSAPService {

	private static final String SEARCH_TYPE_APP = "APP";
	private static final String SEARCH_TYPE_JAN = "JAN";
	private static final String SEARCH_TYPE_AADHAAR = "AADHAAR";

	private final DSAPFeignClient dsapFeignClient;
	private final ObjectMapper objectMapper;
	private final IDsapDao iDsapDao;
	private final IUserProfileTbDao iUserProfileTbDao;
	private final BackToBackTransactionUtility backToBackTransactionUtility;
	private final DsapServiceConfig dsapServiceConfig;

	/** DSAP APIs Starts */

	@Override
	public Object getDsapApplicationStatus(DsapRequestDto dsapRequestDto) {

		validateSearchRequest(dsapRequestDto);

		return processDsapStatusRequest(dsapRequestDto, DsapApiType.APPLICATION_STATUS,
				dsapServiceConfig.getApplicationStatusServiceId(), dsapRequestDto.getSearchValue1(),
				() -> dsapFeignClient.applicationStatus(buildSearchPayload(dsapRequestDto)));
	}

	@Override
	public Object getDsapApplicationTracking(DsapRequestDto dsapRequestDto) {

		validateSearchRequest(dsapRequestDto);

		return processDsapStatusRequest(dsapRequestDto, DsapApiType.APPLICATION_TRACKING,
				dsapServiceConfig.getApplicationTrackingServiceId(), dsapRequestDto.getSearchValue1(),
				() -> dsapFeignClient.applicationTracking(buildSearchPayload(dsapRequestDto)));
	}

	@Override
	public Object getDsapSilicosisApplicationStatus(DsapRequestDto dsapRequestDto) {

		if (isBlank(dsapRequestDto.getRegistrationNo())) {
			throw new CustomException("registrationNo is mandatory!", "registrationNo is mandatory!");
		}

		String registrationNo = dsapRequestDto.getRegistrationNo().trim();

		return processDsapStatusRequest(dsapRequestDto, DsapApiType.SILICOSIS_APPLICATION_STATUS,
				dsapServiceConfig.getSilicosisApplicationStatusServiceId(), registrationNo,
				() -> dsapFeignClient.silicosisApplicationStatus(DsapWsSilicosisRequest.builder()
						.registrationNo(registrationNo)
						.emitraId(dsapRequestDto.getEmitraId())
						.ipAddress(dsapRequestDto.getIpAddress())
						.build()));
	}

	/** DSAP APIs Ends */

	/**
	 * Common flow for all DSAP status APIs:
	 * 1. Save pre-call log
	 * 2. Call webservice -> department API
	 * 3. On department success, deduct citizen token (back-to-back transaction)
	 * 4. Update log and return department response
	 */
	private Object processDsapStatusRequest(DsapRequestDto dsapRequestDto, DsapApiType apiType, String serviceId,
			String consumerKey, Supplier<DsapWsResponseDto> webserviceCall) {

		/** Serialize DSAP Request Dto (also fetches EmitraId for merchant users) */
		String jsonBody = serializeDsapDto(dsapRequestDto);

		Long emitraId = dsapRequestDto.getEmitraId();

		// Save pre-call log to DB
		Long dsapStatusId = iDsapDao.saveDsapStatusReqDetails(apiType.getApiName(), jsonBody, emitraId,
				dsapRequestDto.getMerchantCode(), dsapRequestDto.getUserSsoId(), consumerKey);

		if (dsapStatusId == null || dsapStatusId <= 0) {
			throw new CustomException(Constant.FAILED_MSG, Constant.FAILED_MSG_HIN);
		}

		String errorMessage = null;
		String resJson = null;
		String tokenNumber = null;
		String transStatus = null;

		try {

			/** Call Webservice -> DSAP Department API */
			DsapWsResponseDto wsResponse = invokeWebservice(webserviceCall, apiType);

			if (wsResponse == null || wsResponse.getResponse() == null || wsResponse.getResponse().isNull()) {
				errorMessage = "Empty response from DSAP->" + apiType.getApiName() + " API";
				throw new IllegalStateException(errorMessage);
			}

			JsonNode responseBodyroot = wsResponse.getResponse();
			resJson = responseBodyroot.toString();

			if (!Boolean.TRUE.equals(wsResponse.getSuccess()) || !isDepartmentSuccess(responseBodyroot)) {
				errorMessage = extractMessage(responseBodyroot, "Unable to fetch DSAP application details");
				throw new CustomException(errorMessage, errorMessage);
			}

			if (!hasRecord(responseBodyroot)) {
				errorMessage = "No record found!";
				throw new CustomException(errorMessage, errorMessage);
			}

			/** Back To Back Works only When User is Citizen */
			if (!Constant.CITIZEN_USER_TYPE_ID.equals(dsapRequestDto.getEntityTypeId())) {
				errorMessage = Constant.USER_NOT_CITIZEN_MSG_ENG;
				throw new CustomException(Constant.USER_NOT_CITIZEN_MSG_ENG, Constant.USER_NOT_CITIZEN_MSG_HIN);
			}

			String merchantCode = resolveMerchantCode(dsapRequestDto.getIsMerchant(), dsapRequestDto.getMerchantCode());
			String consumerName = extractConsumerName(responseBodyroot, consumerKey);

			Map<String, Object> data = callBackToBackTransaction(merchantCode, serviceId, "", consumerKey, consumerName,
					dsapRequestDto.getTransMobileNum(), dsapRequestDto.getSsoId(), dsapRequestDto.getEntityTypeId());

			tokenNumber = (String) data.get("tokenNumber");
			transStatus = (String) data.get("transStatus");
			String transactionCode = (String) data.get("transactionCode");
			String transactionMsg = (String) data.get("transactionMsg");

			if (tokenNumber == null || !Constant.SUCCESS_STATUS.equalsIgnoreCase(transStatus)) {
				errorMessage = "Back-to-back transaction failed. transStatus=" + transStatus + ", transactionMsg="
						+ transactionMsg;
				LOGGER.error(errorMessage);
				throw new CustomException(transactionMsg, transactionCode);
			}

			// Internal log update entry starts here
			iDsapDao.updateDsapStatusResDetails(dsapStatusId, tokenNumber, resJson, emitraId, "", transStatus);
			// Internal log update entry ends here

			return responseBodyroot;

		} catch (CustomException e) {
			LOGGER.error("Error in DSAP {} API Call: ", apiType.getApiName(), e);
			iDsapDao.updateDsapStatusResDetails(dsapStatusId, tokenNumber, resJson, emitraId,
					errorMessage != null ? errorMessage : ExceptionUtils.getStackTrace(e), Constant.FAILED_MSG);
			throw e;

		} catch (Exception e) {
			LOGGER.error("Error in DSAP {} API Call: ", apiType.getApiName(), e);
			iDsapDao.updateDsapStatusResDetails(dsapStatusId, tokenNumber, resJson, emitraId,
					ExceptionUtils.getStackTrace(e), Constant.FAILED_MSG);

			String message = errorMessage != null ? errorMessage : "Unable to process DSAP request";
			throw new CustomException(message, message);
		}
	}

	/**
	 * The webservice returns non-2xx status codes (400 / 500) along with a JSON body.
	 * Feign throws FeignException for these, so read the body from the exception.
	 */
	private DsapWsResponseDto invokeWebservice(Supplier<DsapWsResponseDto> webserviceCall, DsapApiType apiType) {
		try {
			return webserviceCall.get();
		} catch (FeignException fe) {
			LOGGER.error("DSAP webservice {} returned status {}", apiType.getApiName(), fe.status(), fe);
			String content = fe.contentUTF8();
			if (content != null && !content.isEmpty()) {
				try {
					return objectMapper.readValue(content, DsapWsResponseDto.class);
				} catch (Exception parseEx) {
					LOGGER.error("Failed to parse DSAP webservice error body", parseEx);
				}
			}
			throw new IllegalStateException("Unable to reach DSAP->" + apiType.getApiName() + " API");
		}
	}

	/** Mirrors the webservice SearchType validation so bad requests do not hit the webservice */
	private void validateSearchRequest(DsapRequestDto dsapRequestDto) {

		if (isBlank(dsapRequestDto.getSearchType())) {
			throw new CustomException("searchType is mandatory!", "searchType is mandatory!");
		}

		String searchType = dsapRequestDto.getSearchType().trim().toUpperCase();
		dsapRequestDto.setSearchType(searchType);

		switch (searchType) {
		case SEARCH_TYPE_APP:
		case SEARCH_TYPE_AADHAAR:
			if (isBlank(dsapRequestDto.getSearchValue1())) {
				throw new CustomException("searchValue1 is mandatory for " + searchType + "!",
						"searchValue1 is mandatory for " + searchType + "!");
			}
			break;

		case SEARCH_TYPE_JAN:
			if (isBlank(dsapRequestDto.getSearchValue1())) {
				throw new CustomException("searchValue1 is mandatory for JAN!", "searchValue1 is mandatory for JAN!");
			}
			if (isBlank(dsapRequestDto.getSearchValue2())) {
				throw new CustomException("searchValue2 is mandatory for JAN!", "searchValue2 is mandatory for JAN!");
			}
			break;

		default:
			throw new CustomException("Invalid searchType. Allowed values are APP, JAN, AADHAAR",
					"Invalid searchType. Allowed values are APP, JAN, AADHAAR");
		}
	}

	private DsapWsSearchRequest buildSearchPayload(DsapRequestDto dsapRequestDto) {
		return DsapWsSearchRequest.builder()
				.searchType(dsapRequestDto.getSearchType())
				.searchValue1(dsapRequestDto.getSearchValue1().trim())
				.searchValue2(dsapRequestDto.getSearchValue2() == null ? "" : dsapRequestDto.getSearchValue2().trim())
				.emitraId(dsapRequestDto.getEmitraId())
				.ipAddress(dsapRequestDto.getIpAddress())
				.build();
	}

	/**
	 * DSAP department APIs use different success flags:
	 * applicationStatus -> "Success", applicationTracking -> "success", silicosis -> "IsSuccess"
	 */
	private boolean isDepartmentSuccess(JsonNode body) {
		for (String field : new String[] { "Success", "success", "IsSuccess", "isSuccess" }) {
			if (body.has(field)) {
				return body.get(field).asBoolean(false);
			}
		}
		return false;
	}

	/** If the department returns a Data/data node, it must not be empty (avoid charging token for no record) */
	private boolean hasRecord(JsonNode body) {
		for (String field : new String[] { "Data", "data" }) {
			if (body.has(field)) {
				JsonNode dataNode = body.get(field);
				return dataNode != null && !dataNode.isNull() && dataNode.size() > 0;
			}
		}
		return true;
	}

	private String extractMessage(JsonNode body, String defaultMessage) {
		for (String field : new String[] { "Message", "message", "error" }) {
			String value = body.path(field).asText(null);
			if (value != null && !value.isEmpty()) {
				return value;
			}
		}
		return defaultMessage;
	}

	/** Applicant name for the back-to-back transaction; falls back to consumerKey */
	private String extractConsumerName(JsonNode body, String defaultName) {
		String name = body.path("ApplicantName").asText(null); // applicationStatus
		if (isBlank(name)) {
			name = body.path("data").path("applicantName").asText(null); // applicationTracking
		}
		if (isBlank(name)) {
			name = body.path("Data").path(0).path("PatientName").asText(null); // silicosis
		}
		return isBlank(name) ? defaultName : name.trim();
	}

	private boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	/** Common Helper Method to Fetch And Set Emitra Id in DSAP Request */
	private void fetchAndSetEmitraId(DsapRequestDto dsapRequestDto) {
		if ("Y".equals(dsapRequestDto.getIsMerchant())) {
			Long emitraId = iUserProfileTbDao.getEmitraIdByCitizenSsoId(dsapRequestDto.getSsoId(),
					dsapRequestDto.getMerchantCode(), dsapRequestDto.getEntityTypeId());
			dsapRequestDto.setEmitraId(emitraId);
		}
	}

	/** Common Helper Method to Serialize DSAP Request Dto */
	private String serializeDsapDto(DsapRequestDto dsapRequestDto) {
		// Fetch EmitraId for internal logs
		fetchAndSetEmitraId(dsapRequestDto);

		try {
			return objectMapper.copy().setSerializationInclusion(Include.NON_NULL)
					.writeValueAsString(dsapRequestDto);
		} catch (JsonProcessingException e) {
			LOGGER.error("Failed to serialize DSAP DTO", e);
			throw new CustomException("Serialization failed", Constant.FAILED_MSG_HIN);
		}
	}

	/** Common Method to Fetch MerchantCode */
	private String resolveMerchantCode(String isMerchant, String merchantCode) {
		return "Y".equalsIgnoreCase(isMerchant) && merchantCode != null ? merchantCode
				: Constant.MERCHANT_CODE_EMITRAINTERNAL;
	}

	/** Common Method to Implement Back to Back Transaction */
	private Map<String, Object> callBackToBackTransaction(String merchantCode, String serviceId, String subServiceId,
			String consumerKey, String consumerName, String mobileNo, String ssoId, Long entityTypeId) {

		BackToBackTxnDTO backToBackTxnDTO = BackToBackTxnDTO.builder().merchantCode(merchantCode).serviceId(serviceId)
				.subServiceId(subServiceId).consumerKey(consumerKey).consumerName(consumerName).mobileNumber(mobileNo)
				.ssoId(ssoId).entityTypeId(entityTypeId).build();

		String backToBackResponse = backToBackTransactionUtility.processBackToBackCitizenTransaction(backToBackTxnDTO);

		JsonNode data;
		try {
			data = objectMapper.readTree(backToBackResponse);
		} catch (Exception e) {
			LOGGER.error("Failed to Read backToBackResponse", e);
			throw new CustomException("backToBackResponse parse failed", Constant.FAILED_MSG_HIN);
		}

		String tokenNumber = data != null ? data.path("TRANSACTIONID").asText(null) : null;
		String transStatus = data != null ? data.path("TRANSACTIONSTATUS").asText("") : "";
		String transactionCode = data != null ? data.path("TRANSACTIONSTATUSCODE").asText("") : "";
		String transactionMsg = data != null ? data.path("MSG").asText("Transaction failed") : "Transaction failed";

		LOGGER.info("DSAP Token: {}, Status: {}, Code: {}", tokenNumber, transStatus, transactionCode);

		if (!transStatus.equalsIgnoreCase("SUCCESS") || !"200".equals(transactionCode)) {
			LOGGER.error("{} CONSUMERKEY: {}", transactionMsg, consumerKey);
		}

		Map<String, Object> resultMap = new HashMap<>();
		resultMap.put("tokenNumber", tokenNumber);
		resultMap.put("transStatus", transStatus);
		resultMap.put("transactionCode", transactionCode);
		resultMap.put("transactionMsg", transactionMsg);

		return resultMap;
	}

}

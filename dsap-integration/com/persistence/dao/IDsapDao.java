package com.persistence.dao;

public interface IDsapDao {

	Long saveDsapStatusReqDetails(String apiName, String reqJson, Long emitraId, String merchantCode, String ssoId,
			String searchKey);

	Long updateDsapStatusResDetails(Long dsapStatusId, String tokenNumber, String resJson, Long emitraId, String error,
			String transStatus);

}

package com.persistence.dao.impl;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.Types;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import com.persistence.dao.IDsapDao;

import oracle.jdbc.OracleTypes;

@Component
public class DsapDao extends BaseHibernateDao implements IDsapDao {

	private static final Logger log = LogManager.getLogger(DsapDao.class);

	@Override
	public Long saveDsapStatusReqDetails(String apiName, String reqJson, Long emitraId, String merchantCode,
			String ssoId, String searchKey) {

		CallableStatement callableStatement = null;
		Long dsapStatusId = 0L;
		Connection connection = null;
		try {

			if (merchantCode == null) {
				merchantCode = "WEB";
			}

			connection = getConnection();
			callableStatement = connection.prepareCall("{call EMITRA.DSAP_APPL_STS_DTL_INS_PRC(?,?,?,?,?,?,?)}");
			callableStatement.registerOutParameter(1, OracleTypes.NUMBER);
			callableStatement.setString(2, apiName);
			callableStatement.setString(3, merchantCode);
			setNullableLong(callableStatement, 4, emitraId);
			callableStatement.setString(5, ssoId);
			callableStatement.setString(6, searchKey);
			callableStatement.setString(7, reqJson);
			callableStatement.executeQuery();
			dsapStatusId = callableStatement.getLong(1);
		} catch (Exception e) {
			log.error("DSAP_APPL_STS_DTL_INS_PRC failed", e);
		} finally {
			closeStatelessConnection(null, callableStatement, null, null, null);
		}

		return dsapStatusId;
	}

	@Override
	public Long updateDsapStatusResDetails(Long dsapStatusId, String tokenNumber, String resJson, Long emitraId,
			String error, String transStatus) {

		CallableStatement callableStatement = null;
		Long isUpdated = 0L;
		Connection connection = null;
		try {
			connection = getConnection();
			callableStatement = connection.prepareCall("{call EMITRA.DSAP_APPL_STS_DTL_UPD_PRC(?,?,?,?,?,?,?)}");
			callableStatement.registerOutParameter(1, OracleTypes.NUMBER);
			callableStatement.setLong(2, dsapStatusId);
			callableStatement.setString(3, tokenNumber);
			setNullableLong(callableStatement, 4, emitraId);
			callableStatement.setString(5, resJson);
			callableStatement.setString(6, error);
			callableStatement.setString(7, transStatus);
			callableStatement.executeQuery();
			isUpdated = callableStatement.getLong(1);
		} catch (Exception e) {
			log.error("DSAP_APPL_STS_DTL_UPD_PRC failed", e);
		} finally {
			closeStatelessConnection(null, callableStatement, null, null, null);
		}

		return isUpdated;
	}

	private void setNullableLong(CallableStatement cs, int index, Long value) throws Exception {
		if (value == null) {
			cs.setNull(index, Types.NUMERIC);
		} else {
			cs.setLong(index, value);
		}
	}

}

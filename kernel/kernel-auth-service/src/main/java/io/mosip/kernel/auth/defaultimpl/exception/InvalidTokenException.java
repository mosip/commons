package io.mosip.kernel.auth.defaultimpl.exception;

/**
 * Malformed or invalid access token on the V2 validate-token path. Mapped to
 * HTTP 401. The original {@code valdiateToken} path lets
 * {@link com.auth0.jwt.exceptions.JWTDecodeException} fall through to HTTP 500.
 */
public class InvalidTokenException extends AuthManagerException {

	private static final long serialVersionUID = 1L;

	/**
	 * @param errorCode    MOSIP error code such as {@code KER-ATH-401}
	 * @param errorMessage error text
	 */
	public InvalidTokenException(String errorCode, String errorMessage) {
		super(errorCode, errorMessage);
	}

	/**
	 * @param errorCode    MOSIP error code such as {@code KER-ATH-401}
	 * @param errorMessage error text
	 * @param cause        decode or validation failure
	 */
	public InvalidTokenException(String errorCode, String errorMessage, Throwable cause) {
		super(errorCode, errorMessage, cause);
		setErrorCode(errorCode);
	}
}

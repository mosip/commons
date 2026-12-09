package io.mosip.kernel.websub.api.filter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import io.mosip.kernel.websub.api.annotation.PreAuthenticateContentAndVerifyIntent;
import io.mosip.kernel.websub.api.config.IntentVerificationConfig;
import io.mosip.kernel.websub.api.constants.WebSubClientConstants;
import io.mosip.kernel.websub.api.constants.WebSubClientErrorCode;
import io.mosip.kernel.websub.api.exception.WebSubClientException;
import io.mosip.kernel.websub.api.verifier.IntentVerifier;
import io.swagger.models.HttpMethod;
import lombok.Setter;

/**
 * This filter is used for handle intent verification request by hub after subscribe and unsubscribe
 * operations with help of metadata collected by {@link PreAuthenticateContentAndVerifyIntent} and
 * {@link IntentVerificationConfig} class.
 * 
 * @author Urvil Joshi
 *
 */
public class IntentVerificationFilter extends OncePerRequestFilter {
	
	private static final Logger LOGGER = LoggerFactory.getLogger(IntentVerificationFilter.class);

	private IntentVerifier intentVerifier;

	/**
	 * Callback path to subscribed topic, set by {@link IntentVerificationConfig}.
	 */
	@Setter
	private Map<String, String> mappings = null;

	/**
	 * Creates a filter that uses {@code intentVerifier} for hub GET verification.
	 *
	 * @param intentVerifier matcher for topic (and optionally mode)
	 */
	public IntentVerificationFilter(IntentVerifier intentVerifier) {
		this.intentVerifier = intentVerifier;
	}

	/**
	 * Handles hub GET intent verification for registered callbacks; otherwise
	 * continues the chain.
	 *
	 * @param request     incoming request
	 * @param response    servlet response (challenge is written on success)
	 * @param filterChain remaining filters / servlet
	 * @throws ServletException if the chain fails
	 * @throws IOException      if the challenge cannot be written
	 */
	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {		
		String topic=matchCallbackURL(request.getRequestURI());
		if (request.getMethod().equals(HttpMethod.GET.name()) && topic!=null) {
			String topicReq = request.getParameter(WebSubClientConstants.HUB_TOPIC);			
			String modeReq = request.getParameter(WebSubClientConstants.HUB_MODE);
			String mode = request.getParameter("intentMode");
	        if(modeReq.equals("denied")) {
	        	String reason = request.getParameter("hub.reason");
	        	reason = reason.replaceAll("[\n\r\t]", " - ");
	        	LOGGER.error("intent verification failed : {}",reason);
	        	response.setStatus(HttpServletResponse.SC_NOT_FOUND);
	        	response.getWriter().flush();
				response.getWriter().close();
	        }
			if (intentVerifier.isIntentVerified(topic,
					mode, topicReq, modeReq)) {
				response.setStatus(HttpServletResponse.SC_ACCEPTED);
				try {
					String challange =request.getParameter(WebSubClientConstants.HUB_CHALLENGE);
					String encodedChallange = Encode.forHtml(challange);
					response.getWriter().write(encodedChallange);
					response.getWriter().flush();
					response.getWriter().close();
				} catch (IOException exception) {
					LOGGER.error("error received while writing challange back"+exception.getMessage());
					throw new WebSubClientException(WebSubClientErrorCode.IO_ERROR.getErrorCode(),
							WebSubClientErrorCode.IO_ERROR.getErrorMessage().concat(exception.getMessage()));
				}

			} else {
				topicReq = sanitizeForLog(topicReq);
				modeReq = sanitizeForLog(modeReq);
				mode = sanitizeForLog(mode);
				LOGGER.error("intent verification failed: {} {} {} {}",topic,mode,topicReq,modeReq);
				response.setStatus(HttpServletResponse.SC_NOT_FOUND);
				response.getWriter().flush();
				response.getWriter().close();
			}

		} else {
			filterChain.doFilter(request, response);
		}
	}

	/**
	 * Replaces line breaks for log output. {@code null} stays {@code null}.
	 *
	 * @param value hub or intent parameter
	 * @return sanitized value, or {@code null}
	 */
	private static String sanitizeForLog(String value) {
		return value == null ? null : value.replaceAll("[\n\r\t]", " - ");
	}

	/**
	 * Resolves the subscribed topic for this request URI, including templated paths
	 * such as {@code /callback/{id}}.
	 *
	 * @param requestURI servlet path of the incoming request
	 * @return mapped topic, or {@code null} if this is not a registered callback
	 */
	private String matchCallbackURL(String requestURI) {
		if(mappings.containsKey(requestURI)) {
			return mappings.get(requestURI);
		}else {
			Set<String> mappingKeys=mappings.keySet();
			for(String keys:mappingKeys){
				int pathParamIndex=keys.indexOf("/{");
				if(pathParamIndex==-1) {
					continue;
				}
				String url =keys.substring(0,pathParamIndex );
				if(requestURI.contains(url)) {
					int pathParamCount=keys.split("\\/\\{").length - 1;
					if(requestURI.substring(pathParamIndex).split("\\/").length-1==pathParamCount) {
						return mappings.get(keys);
					};
				}
			}
		}
		return null;
	}
}

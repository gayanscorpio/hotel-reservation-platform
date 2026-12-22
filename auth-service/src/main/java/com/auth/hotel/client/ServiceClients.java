package com.auth.hotel.client;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Services allowed to ask for a token:
 * auth.service-clients.<client-id>=<secret> (from config or a Kubernetes
 * Secret).
 */
@Component
@ConfigurationProperties(prefix = "auth")
public class ServiceClients {

	private Map<String, String> serviceClients = new HashMap<>();

	public Map<String, String> getServiceClients() {
		return serviceClients;
	}

	public void setServiceClients(Map<String, String> serviceClients) {
		this.serviceClients = serviceClients;
	}

}

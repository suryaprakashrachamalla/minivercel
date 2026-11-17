package com.minivercel.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

import org.springframework.context.annotation.Configuration;

/**
 * API documentation at /swagger-ui.html (raw spec at /v3/api-docs). Every endpoint is marked as
 * needing the bearer token, so Swagger UI's "Authorize" button works: paste the accessToken from
 * POST /api/auth/login. The few public endpoints simply ignore it.
 */
@Configuration
@OpenAPIDefinition(
		info = @Info(title = "MiniVercel API", version = "1.0",
				description = "Connect a GitHub repository, deploy it, follow the build live, and get a URL."),
		security = @SecurityRequirement(name = OpenApiConfig.BEARER))
@SecurityScheme(name = OpenApiConfig.BEARER, type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {

	static final String BEARER = "bearer-jwt";

}

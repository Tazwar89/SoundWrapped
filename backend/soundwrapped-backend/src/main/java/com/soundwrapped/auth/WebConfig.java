package com.soundwrapped.auth;

import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class WebConfig implements WebMvcConfigurer {
	private final AuthService auth;
	private final String frontendUrl;

	public WebConfig(AuthService auth, @Value("${app.frontend-url}") String frontendUrl) {
		this.auth = auth;
		this.frontendUrl = frontendUrl;
	}

	@Override
	public void addCorsMappings(CorsRegistry registry) {
		registry.addMapping("/api/**").allowedOrigins(frontendUrl)
				.allowedMethods("GET", "POST", "DELETE").allowedHeaders("*");
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
				if ("OPTIONS".equals(req.getMethod()))
                    return true;

                String header = req.getHeader("Authorization");
				var urn = header != null && header.startsWith("Bearer ")
						? auth.authenticate(header.substring(7)) : java.util.Optional.<String>empty();

                if (urn.isEmpty()) {
					res.setStatus(401);

					return false;
				}

				req.setAttribute("urn", urn.get());

                return true;
			}
		}).addPathPatterns("/api/**").excludePathPatterns("/api/auth/login", "/api/auth/exchange");
	}
}
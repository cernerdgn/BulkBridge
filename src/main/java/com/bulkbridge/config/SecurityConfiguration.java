package com.bulkbridge.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@OpenAPIDefinition(
        info =
                @Info(
                        title = "BulkBridge API",
                        version = "v1",
                        description = "Streaming CSV customer import"))
@SecurityScheme(name = "basicAuth", type = SecuritySchemeType.HTTP, scheme = "basic")
public class SecurityConfiguration {
    @Bean
    InMemoryUserDetailsManager users(
            @Value("${bulkbridge.auth.username:admin}") String username,
            @Value("${bulkbridge.auth.password:}") String password) {
        if (password.length() < 10)
            throw new IllegalArgumentException("AUTH_PASSWORD must have at least 10 characters");
        return new InMemoryUserDetailsManager(
                User.withUsername(username)
                        .password("{bcrypt}" + new BCryptPasswordEncoder().encode(password))
                        .roles("IMPORT")
                        .build());
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(
                                                "/actuator/health",
                                                "/v3/api-docs/**",
                                                "/swagger-ui/**",
                                                "/swagger-ui.html",
                                                "/",
                                                "/index.html",
                                                "/assets/**",
                                                "/favicon.ico")
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                .httpBasic(
                        basic ->
                                basic.authenticationEntryPoint(
                                        (request, response, exception) -> {
                                            response.setStatus(401);
                                            response.setHeader(
                                                    "WWW-Authenticate",
                                                    "Basic realm=\"BulkBridge\"");
                                            response.setContentType("application/json");
                                            response.getWriter()
                                                    .write(
                                                            "{\"code\":\"UNAUTHORIZED\",\"message\":\"Authentication required\"}");
                                        }))
                .exceptionHandling(
                        errors ->
                                errors.accessDeniedHandler(
                                        (request, response, exception) -> {
                                            response.setStatus(403);
                                            response.setContentType("application/json");
                                            response.getWriter()
                                                    .write(
                                                            "{\"code\":\"FORBIDDEN\",\"message\":\"Access denied\"}");
                                        }))
                .build();
    }
}

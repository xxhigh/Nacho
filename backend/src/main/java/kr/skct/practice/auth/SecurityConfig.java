package kr.skct.practice.auth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean
    @ConditionalOnProperty(name = "app.auth.google.enabled", havingValue = "true")
    ClientRegistrationRepository googleClientRegistration(
            @Value("${app.auth.google.client-id}") String clientId,
            @Value("${app.auth.google.client-secret}") String clientSecret,
            @Value("${app.auth.google.redirect-uri}") String redirectUri) {
        ClientRegistration google = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .redirectUri(redirectUri)
                .scope("openid", "profile", "email")
                .clientName("Google")
                .build();
        return new InMemoryClientRegistrationRepository(google);
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ObjectProvider<ClientRegistrationRepository> registrations,
            GoogleOidcUserService oidcUsers,
            @Value("${app.auth.google.enabled:false}") boolean googleEnabled,
            @Value("${app.auth.frontend-url:http://localhost:5173}") String frontendUrl) throws Exception {
        http.authorizeHttpRequests(authorize -> {
                    if (googleEnabled) {
                        authorize.requestMatchers("/api/auth/csrf", "/api/exams", "/api/exams/**",
                                        "/api/attempts/**", "/api/media/**")
                                .authenticated();
                    }
                    authorize.anyRequest().permitAll();
                })
                .csrf(csrf -> {
                    // The admin API uses its own secret header, not the browser session.
                    csrf.ignoringRequestMatchers(googleEnabled ? "/api/admin/**" : "/api/**");
                })
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)));

        if (registrations.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth
                    .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUsers))
                    .successHandler((request, response, authentication) -> response.sendRedirect(frontendUrl + "/"))
                    .failureHandler((request, response, exception) -> response.sendRedirect(frontendUrl + "/login?error=google")));
        }
        return http.build();
    }
}

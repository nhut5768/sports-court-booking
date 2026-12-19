package vn.uth.court;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

@Configuration
public class SecurityConfig {

  @Bean
  Clock clock() {
    return Clock.system(AppConstants.ZONE);
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  /** Đăng nhập bằng email hoặc số điện thoại; tên đăng nhập trong phiên luôn là email. */
  @Bean
  UserDetailsService userDetailsService(AccountService accounts) {
    return login ->
        accounts
            .findByLogin(login)
            .map(AccountPasswordPrincipal::new)
            .orElseThrow(
                () -> new UsernameNotFoundException("Không tìm thấy tài khoản"));
  }

  @Bean
  SecurityFilterChain filterChain(HttpSecurity http,
      org.springframework.beans.factory.ObjectProvider<org.springframework.security.oauth2.client.registration.ClientRegistrationRepository> clients,
      GoogleOidcUserService googleUsers, AccountRepository accounts, RoleLoginSuccessHandler success,
      GoogleOAuthFailureHandler googleFailure) throws Exception {
    http.authorizeHttpRequests(
            authorization ->
                authorization
                    .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll()
                    // Webhook SePay: tự xác thực bằng khóa API riêng của từng chủ sân / Sân Nhà
                    .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/sepay/webhook").permitAll()
                    // Kèo giao lưu: list and detail are public; joining and chat need an account; owners open matches under /owner.
                    .requestMatchers(org.springframework.http.HttpMethod.GET, "/matches", "/matches/{id:\\d+}").permitAll()
                    // Cộng đồng: bảng tin và trang bài ai cũng xem được (link chia sẻ ra Zalo, Facebook); đăng, thích, bình luận cần tài khoản.
                    .requestMatchers(org.springframework.http.HttpMethod.GET, "/community", "/community/{id:\\d+}").permitAll()
                    .requestMatchers(
                        "/",
                        "/courts/**",
                        "/login", "/email/**", "/password/**", "/terms/owners", "/policies/booking", "/app", "/app/login/**", "/robots.txt", "/sitemap.xml", "/favicon.ico", "/sw.js", "/offline.html",
                        "/register",
                        "/register/customer",
                        "/register/owner",
                        "/register/verify",
                        "/register/resend",
                        "/css/**",
                        "/vendor/**",
                        "/images/**",
                        "/fonts/**",
                        "/media/**",
                        "/health",
                        "/api/assistant/**",
                        "/error")
                    .permitAll()
                    .requestMatchers("/api/messages/**", "/messages/**", "/messages")
                    .hasAnyRole("CUSTOMER", "OWNER")
                    .requestMatchers("/admin", "/admin/**").hasRole("ADMIN")
                    .requestMatchers("/owner/bookings/*/temp-password", "/owner/bookings/*/temp-password/**").denyAll()
                    .requestMatchers("/owner", "/owner/**")
                    .hasRole("OWNER")
                    .anyRequest()
                    .authenticated())
        // Webhook SePay là lời gọi máy-tới-máy: không dùng cookie phiên, mỗi yêu cầu tự xác thực bằng
        // khóa "Authorization: Apikey ..." (chỉ lưu SHA-256), nên CSRF không áp dụng cho đúng một đường này.
        .csrf(csrf -> csrf.ignoringRequestMatchers("/api/sepay/webhook")) // NOSONAR: java:S4502 đã xem xét, xem chú thích trên
        .formLogin(
            form ->
                form.loginPage("/login")
                    .successHandler(success)
                    .permitAll())
        .logout(
            logout ->
                logout.logoutSuccessUrl("/?logout"))
        .headers(
            headers ->
                headers
                    .contentTypeOptions(options -> {})
                    .referrerPolicy(
                        referrer ->
                            referrer.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy
                                    .STRICT_ORIGIN_WHEN_CROSS_ORIGIN)));

    http.exceptionHandling(errors -> errors.defaultAuthenticationEntryPointFor(
        new org.springframework.security.web.authentication.HttpStatusEntryPoint(org.springframework.http.HttpStatus.UNAUTHORIZED),
        request -> request.getRequestURI().startsWith(request.getContextPath() + "/api/messages/")));
    var registrations = clients.getIfAvailable();
    if (GoogleOAuthConfig.googleEnabled(registrations)) {
      var resolver = new org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver(
          registrations, "/oauth2/authorization");
      resolver.setAuthorizationRequestCustomizer(builder ->
          builder.additionalParameters(parameters -> parameters.put("prompt", "select_account")));
      http.oauth2Login(oauth -> oauth
          .clientRegistrationRepository(registrations)
          .loginPage("/login")
          .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver))
          .userInfoEndpoint(info -> info.oidcUserService(googleUsers))
          .successHandler(success)
          .failureHandler(googleFailure));
    }
    http.addFilterBefore(new AccountSessionFilter(accounts), org.springframework.security.web.access.intercept.AuthorizationFilter.class);
    return http.build();
  }
}

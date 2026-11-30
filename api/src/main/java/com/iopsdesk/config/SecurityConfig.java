package com.iopsdesk.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.module.auth.jwt.JwtAuthenticationFilter;
import com.iopsdesk.module.auth.jwt.JwtTokenProvider;
import com.iopsdesk.module.auth.service.TokenVersionService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * HTTP 层默认要求登录（JWT Cookie），仅放行登录/刷新与匿名菜单查询；
 * 细粒度数据权限由 @access.canUse 方法级注解决定。
 * 注意：/api/v1/servers 不在白名单内，它只靠 @PreAuthorize 拦截，一旦注解被误删就会裸奔。
 */
@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtTokenProvider jwtTokenProvider;
    private final TokenVersionService tokenVersionService;
    private final ObjectMapper objectMapper;

    @Value("${app.cors.allowed-origins:http://localhost:5173}")
    private String allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 默认要求登录，避免新增 Controller 漏写 @PreAuthorize 后变成裸接口。
                // 只放行必要的匿名入口；细粒度数据权限仍由 @access.canUse 方法级注解决定。
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                // N-06：access token 过期后也必须能清 Cookie，
                                // 否则共享终端上 7 天有效的 refresh Cookie 会残留。
                                "/api/v1/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/menus").permitAll()
                        // 登录页需要在未登录状态下拉取 LPAR 列表；该接口只返回服务器名，不含用户态数据
                        .requestMatchers(HttpMethod.GET, "/api/v1/servers/options").permitAll()
                        // 健康探针：check.sh / Service Commander / 监控作业都用无凭证的 curl 访问，
                        // 不放行的话探针永远 401，自动重启会陷入“一直认为服务没起来”的循环。
                        // 只放行 GET health（show-details=never，只暴露 UP/DOWN）；metrics/prometheus 仍需登录。
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    objectMapper.writeValue(response.getWriter(), ApiResponse.fail(
                            ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getDefaultMessage()));
                }))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .addFilterAfter(new JwtAuthenticationFilter(jwtTokenProvider, tokenVersionService),
                        SecurityContextHolderFilter.class);
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(Arrays.stream(allowedOrigins.split(",")).map(String::trim).toList());
        configuration.setAllowedMethods(List.of(HttpMethod.GET.name(), HttpMethod.POST.name(),
                HttpMethod.PUT.name(), HttpMethod.DELETE.name(), HttpMethod.OPTIONS.name()));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
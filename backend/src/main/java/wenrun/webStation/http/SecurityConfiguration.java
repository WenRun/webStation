package wenrun.webStation.http;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
    // 只向访客开放列出的只读入口，新加接口不默认对外暴露。
    private static final String[] PUBLIC_READ_ROUTES = {
            "/", "/help", "/privacy", "/login", "/favicon.svg", "/assets/**",
            "/api/home", "/api/site/public", "/livez", "/readyz"
    };
    private static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'";

    @Bean
    SecurityFilterChain webstationSecurity(HttpSecurity http, JsonMapper json) throws Exception {
        return http
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                // 动态 API 和静态指纹文件使用不同缓存策略，由各自处理器设置头。
                .headers(headers -> headers.cacheControl(cache -> cache.disable())
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP)))
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_READ_ROUTES).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBLIC_READ_ROUTES).permitAll()
                        .requestMatchers("/api/me/**", "/api/admin/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(handlers -> handlers
                        .authenticationEntryPoint((request, response, error) -> {
                            if (isPrivateApi(request)) {
                                write(json, request, response, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "需要登录。");
                            } else {
                                write(json, request, response, HttpStatus.NOT_FOUND, "NOT_FOUND", "请求的资源不存在。");
                            }
                        })
                        .accessDeniedHandler((request, response, error) ->
                                write(json, request, response, HttpStatus.FORBIDDEN, "FORBIDDEN", "不允许执行此操作。")))
                .build();
    }

    @Bean
    UserDetailsService disabledWebLogin() {
        // P1.2 接入真实登录前，显式禁用 Spring Boot 自动生成的开发账号。
        return ignored -> { throw new UsernameNotFoundException("Web sign-in has not been enabled"); };
    }

    @Bean
    CookieSerializer sessionCookieSerializer() {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setUseHttpOnlyCookie(true);
        serializer.setUseSecureCookie(true);
        serializer.setSameSite("Lax");
        serializer.setCookiePath("/");
        return serializer;
    }

    private static boolean isPrivateApi(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals("/api/me") || path.startsWith("/api/me/")
                || path.equals("/api/admin") || path.startsWith("/api/admin/");
    }

    private static void write(JsonMapper json, HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                              String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        json.writeValue(response.getOutputStream(), ApiProblem.of(request, code, message));
    }
}
